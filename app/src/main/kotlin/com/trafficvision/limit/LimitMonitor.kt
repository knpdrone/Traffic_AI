package com.trafficvision.limit

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Bundle
import android.os.Looper
import com.trafficvision.core.AppState
import com.trafficvision.core.LimitInfo
import com.trafficvision.core.Prefs
import com.trafficvision.data.Db
import com.trafficvision.engine.SpeedLimit
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors

/**
 * Follows the phone's GPS position and keeps [AppState.limit] up to date.
 * Order of preference: manual setting, saved result for this spot (works offline), OpenStreetMap lookup (needs internet).
 */
class LimitMonitor private constructor(private val ctx: Context) {
    companion object {
        private const val FOUND_TTL = 30L * 24 * 3600 * 1000
        private const val MISSING_TTL = 24L * 3600 * 1000
        @Volatile private var inst: LimitMonitor? = null
        fun get(c: Context): LimitMonitor = inst ?: synchronized(this) { inst ?: LimitMonitor(c.applicationContext).also { inst = it } }
    }

    private val prefs = Prefs(ctx)
    private val db = Db.get(ctx)
    private val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    private val io = Executors.newSingleThreadExecutor()
    private var users = 0
    @Volatile private var fetching = false
    private var lastFetchMs = 0L

    private val listener = object : LocationListener {
        override fun onLocationChanged(l: Location) { AppState.location = l; resolve(l) }
        @Deprecated("legacy") override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {}
    }

    fun hasPermission(): Boolean =
        ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ctx.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    @Synchronized fun start() {
        users++
        if (users > 1) return
        if (!hasPermission()) { publish(LimitInfo(manualOrNull(), if (manualOrNull() != null) "Manual setting" else "Location permission needed", null)); return }
        for (p in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
            try { if (lm.isProviderEnabled(p)) lm.requestLocationUpdates(p, 2000L, 3f, listener, Looper.getMainLooper()) } catch (_: Exception) { }
        }
        val last = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
            .mapNotNull { try { lm.getLastKnownLocation(it) } catch (_: Exception) { null } }.maxByOrNull { it.time }
        if (last != null) { AppState.location = last; resolve(last) } else refresh()
    }

    @Synchronized fun stop() {
        if (users == 0) return
        users--
        if (users == 0) try { lm.removeUpdates(listener) } catch (_: Exception) { }
    }

    private fun manualOrNull(): Int? = prefs.manualLimit.takeIf { it > 0 }

    /** Re-evaluate with the latest location (e.g. after the manual limit changed). */
    fun refresh() {
        val l = AppState.location
        if (l != null) resolve(l) else publish(LimitInfo(manualOrNull(), if (manualOrNull() != null) "Manual setting" else if (hasPermission()) "Waiting for GPS..." else "Location permission needed", null))
    }

    private fun publish(i: LimitInfo) { AppState.limit = i; AppState.notifyChanged() }

    private fun resolve(l: Location) {
        manualOrNull()?.let { publish(LimitInfo(it, "Manual setting", null)); return }
        val key = SpeedLimit.cacheKey(l.latitude, l.longitude)
        io.execute {
            val now = System.currentTimeMillis()
            val c = db.getLimit(key)
            if (c != null && now - c.ts < (if (c.kmh != null) FOUND_TTL else MISSING_TTL)) {
                publish(if (c.kmh != null) LimitInfo(c.kmh, "OpenStreetMap (saved)", c.road) else LimitInfo(null, "No limit data for this road", null))
                return@execute
            }
            if (!prefs.onlineLimit) { publish(LimitInfo(null, "Online lookup is off", null)); return@execute }
            if (!online()) { publish(LimitInfo(null, "Offline: no saved limit here", null)); return@execute }
            if (fetching || now - lastFetchMs < 4000) return@execute
            fetching = true; lastFetchMs = now
            try {
                val r = SpeedLimit.fromOverpass(http(l.latitude, l.longitude), l.latitude, l.longitude)
                db.putLimit(key, r.kmh, r.road)
                publish(if (r.kmh != null) LimitInfo(r.kmh, "OpenStreetMap", r.road) else LimitInfo(null, "No limit data for this road", r.road))
            } catch (e: Exception) {
                publish(LimitInfo(null, "Online lookup failed", null))
            } finally { fetching = false }
        }
    }

    private fun online(): Boolean {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun http(lat: Double, lon: Double): String {
        val c = URL("https://overpass-api.de/api/interpreter").openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"; c.doOutput = true; c.connectTimeout = 8000; c.readTimeout = 12000
            c.setRequestProperty("User-Agent", "TrafficVisionPro/0.2 (Android)")
            c.outputStream.use { it.write(("data=" + URLEncoder.encode(SpeedLimit.buildQuery(lat, lon), "UTF-8")).toByteArray()) }
            if (c.responseCode != 200) throw java.io.IOException("HTTP " + c.responseCode)
            return c.inputStream.bufferedReader().readText()
        } finally { c.disconnect() }
    }
}

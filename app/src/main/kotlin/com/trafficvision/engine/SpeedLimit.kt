package com.trafficvision.engine

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt

data class RoadLimit(val kmh: Int?, val road: String?)

/** Pure helpers for the OpenStreetMap speed-limit lookup. */
object SpeedLimit {
    const val CACHE_STEP_DEG = 0.0005 // about 55 m

    fun cacheKey(lat: Double, lon: Double): String {
        val a = Math.round(lat / CACHE_STEP_DEG); val b = Math.round(lon / CACHE_STEP_DEG)
        return "$a,$b"
    }

    fun buildQuery(lat: Double, lon: Double, radiusM: Int = 40): String =
        "[out:json][timeout:10];way(around:$radiusM,$lat,$lon)" +
            "[\"highway\"~\"^(motorway|trunk|primary|secondary|tertiary|unclassified|residential|living_street|road|" +
            "motorway_link|trunk_link|primary_link|secondary_link|tertiary_link)\$\"];out tags geom;"

    /** OSM maxspeed value to km/h. "50" -> 50, "30 mph" -> 48. Non-numeric values ("none", "IN:urban", "walk") -> null. */
    fun parseMaxspeed(v: String?): Int? {
        if (v == null) return null
        val t = v.trim().lowercase()
        val m = Regex("^(\\d{1,3})(?:\\s*(km/h|kmh|mph))?$").matchEntire(t) ?: return null
        val n = m.groupValues[1].toInt()
        val kmh = if (m.groupValues[2] == "mph") (n * 1.609344).roundToInt() else n
        return kmh.takeIf { it in 5..200 }
    }

    /** Picks the nearest road to ([lat],[lon]) from an Overpass `out tags geom` response and returns its limit. */
    fun fromOverpass(json: String, lat: Double, lon: Double): RoadLimit {
        val root = MiniJson.parse(json) as? Map<*, *> ?: return RoadLimit(null, null)
        val els = root["elements"] as? List<*> ?: return RoadLimit(null, null)
        var bestD = Double.MAX_VALUE
        var best: Map<*, *>? = null
        for (e in els) {
            val el = e as? Map<*, *> ?: continue
            val geom = el["geometry"] as? List<*> ?: continue
            val d = distToPolylineM(lat, lon, geom)
            if (d < bestD) { bestD = d; best = el }
        }
        val tags = best?.get("tags") as? Map<*, *> ?: return RoadLimit(null, null)
        val kmh = parseMaxspeed(tags["maxspeed"] as? String)
            ?: parseMaxspeed(tags["maxspeed:forward"] as? String)
            ?: parseMaxspeed(tags["maxspeed:backward"] as? String)
        return RoadLimit(kmh, (tags["name"] as? String) ?: (tags["ref"] as? String))
    }

    private fun distToPolylineM(lat: Double, lon: Double, geom: List<*>): Double {
        val kx = 111_320.0 * cos(lat * PI / 180.0)
        val ky = 110_540.0
        val pts = geom.mapNotNull { g ->
            val m = g as? Map<*, *> ?: return@mapNotNull null
            val la = (m["lat"] as? Double) ?: return@mapNotNull null
            val lo = (m["lon"] as? Double) ?: return@mapNotNull null
            doubleArrayOf((lo - lon) * kx, (la - lat) * ky)
        }
        if (pts.isEmpty()) return Double.MAX_VALUE
        if (pts.size == 1) return hypot(pts[0][0], pts[0][1])
        var best = Double.MAX_VALUE
        for (i in 0 until pts.size - 1) {
            val ax = pts[i][0]; val ay = pts[i][1]; val bx = pts[i + 1][0]; val by = pts[i + 1][1]
            val dx = bx - ax; val dy = by - ay
            val len2 = dx * dx + dy * dy
            val t = if (len2 == 0.0) 0.0 else ((-ax) * dx + (-ay) * dy) / len2
            val tc = t.coerceIn(0.0, 1.0)
            best = minOf(best, hypot(ax + tc * dx, ay + tc * dy))
        }
        return best
    }
}

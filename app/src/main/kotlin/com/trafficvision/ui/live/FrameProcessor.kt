package com.trafficvision.ui.live

import android.content.Context
import android.graphics.Bitmap
import com.trafficvision.anpr.PlateReader
import com.trafficvision.core.AppState
import com.trafficvision.core.Prefs
import com.trafficvision.data.Captures
import com.trafficvision.data.Db
import com.trafficvision.detection.OnnxDetector
import com.trafficvision.engine.Calibration
import com.trafficvision.engine.Classes
import com.trafficvision.engine.Det
import com.trafficvision.engine.PlateOutcome
import com.trafficvision.engine.PlateVoter
import com.trafficvision.engine.RecordManager
import com.trafficvision.engine.SpeedEstimator
import com.trafficvision.engine.Track
import com.trafficvision.engine.Tracker
import com.trafficvision.engine.VehicleRecord
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

class Shown(val id: Int, val det: Det, val label: String, val alert: Boolean)
class FrameResult(val shown: List<Shown>, val frameW: Int, val frameH: Int, val summary: String)
class OverspeedEvent(val trackId: Int, val speedKmh: Float, val limitKmh: Int, val plate: String?, val vehicleType: String)

/**
 * The whole per-frame pipeline: detect -> track -> (new vehicle: save record + photo) -> speed -> plate reading -> overspeed.
 * [process] may be called from any single thread; plate-read callbacks synchronise on the same lock.
 */
class FrameProcessor(
    private val ctx: Context,
    private val detector: OnnxDetector,
    private val source: String,
    private val onOverspeed: (OverspeedEvent) -> Unit,
) {
    private class TS {
        val voter = PlateVoter()
        val plateImages = HashMap<String, Bitmap>()
        var assigned: String? = null
        var lastOcrMs = 0L
        var speed: Float? = null
        var overspeed = false
        var photoArea = 0f
        var photoUpdates = 0
    }

    private val prefs = Prefs(ctx)
    private val db = Db.get(ctx)
    private val tracker = Tracker()
    private val manager = RecordManager(db, prefs.mergeWindowSec * 1000L)
    private val speed = SpeedEstimator(prefs.calibration)
    private val reader: PlateReader? = if (prefs.anprOn) PlateReader { prefs.plateMode } else null
    private val states = HashMap<Int, TS>()
    private val lock = Any()
    private val worker = Executors.newSingleThreadExecutor()
    @Volatile private var ocrBusy = false
    @Volatile private var closed = false
    private val session = "S" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())

    fun setCalibration(c: Calibration) { synchronized(lock) { speed.calibration = c } }

    fun process(bmp: Bitmap, tMs: Long): FrameResult = synchronized(lock) {
        val now = System.currentTimeMillis()
        val dets = detector.detect(bmp)
        val newly = tracker.update(dets)

        for (t in tracker.removed) finishTrack(t.id, now)

        for (t in newly) {
            val crop = crop(bmp, t.x1, t.y1, t.x2, t.y2, 0.06f) ?: continue
            val path = Captures.save(ctx, session, "v_${t.id}_$now", crop)
            val loc = AppState.location
            val rec = VehicleRecord(
                sessionId = session, trackId = t.id, ts = now, lastTs = now, vehicleType = Classes.NAMES[t.cls], confidence = t.meanConf,
                lat = loc?.latitude, lon = loc?.longitude, vehicleImage = path, source = source, model = detector.label,
            )
            manager.onConfirmed(rec)
            states[t.id] = TS().also { it.photoArea = (t.x2 - t.x1) * (t.y2 - t.y1) }
            crop.recycle()
        }

        var ocrPick: Track? = null
        val calibrated = prefs.calibrated
        val shown = ArrayList<Shown>()
        for (t in tracker.visibleTracks()) {
            val st = states[t.id]
            var label = "#${t.id} ${Classes.NAMES[t.cls]} ${(t.meanConf * 100).toInt()}%"
            var alert = false
            if (st != null) {
                val live = t.missed == 0
                if (live && calibrated) {
                    speed.update(t.id, t.y2, bmp.height, tMs)?.let { v -> onSpeed(t, st, v) }
                }
                // better photo as the vehicle approaches the camera
                val area = (t.x2 - t.x1) * (t.y2 - t.y1)
                if (live && st.photoUpdates < 2 && area > st.photoArea * 1.4f) {
                    crop(bmp, t.x1, t.y1, t.x2, t.y2, 0.06f)?.let { c ->
                        val old = manager.recordOf(t.id)?.vehicleImage
                        Captures.save(ctx, session, "v_${t.id}_$now", c)?.let { p -> manager.onVehicleImage(t.id, p); if (old != null && old != p) Captures.delete(ctx, old) }
                        c.recycle()
                    }
                    st.photoArea = area; st.photoUpdates++
                }
                st.speed?.let { label += " " + it.toInt() + " km/h" }
                manager.recordOf(t.id)?.plate?.let { label += " $it" }
                alert = st.overspeed
                if (reader != null && live && st.assigned == null && st.voter.attempts < 12 && now - st.lastOcrMs > 600 &&
                    minOf(t.x2 - t.x1, t.y2 - t.y1) >= 60f && area >= 9000f &&
                    (ocrPick == null || area > (ocrPick.x2 - ocrPick.x1) * (ocrPick.y2 - ocrPick.y1))) ocrPick = t
            }
            shown.add(Shown(t.id, t.asDet(), label, alert))
        }

        if (reader != null && !ocrBusy && ocrPick != null) startOcr(bmp, ocrPick, now)

        val sb = StringBuilder("Total: ${tracker.totalCount}")
        for (i in tracker.counts.indices) if (tracker.counts[i] > 0) sb.append("  ${Classes.NAMES[i]}: ${tracker.counts[i]}")
        FrameResult(shown, bmp.width, bmp.height, sb.toString())
    }

    private fun onSpeed(t: Track, st: TS, v: Float) {
        val limit = AppState.limit.kmh
        val over = limit != null && v > limit + prefs.toleranceKmh
        st.speed = v
        manager.onSpeed(t.id, v, limit, over)
        if (over) {
            st.overspeed = true
            onOverspeed(OverspeedEvent(t.id, v, limit!!, manager.recordOf(t.id)?.plate, Classes.NAMES[t.cls]))
        }
    }

    private fun startOcr(bmp: Bitmap, t: Track, now: Long) {
        // plates sit in the lower part of a vehicle: skip the top 30% to avoid stickers, signs and the rider
        val h = t.y2 - t.y1
        val crop = crop(bmp, t.x1, t.y1 + 0.30f * h, t.x2, t.y2, 0.03f) ?: return
        val st = states[t.id] ?: return
        st.lastOcrMs = now; st.voter.noteAttempt()
        ocrBusy = true
        val tid = t.id
        reader!!.read(crop) { res ->
            if (closed) { res?.plateImage?.recycle(); crop.recycle(); ocrBusy = false; return@read }
            try { worker.execute {
                try {
                    synchronized(lock) {
                        val s = states[tid]
                        if (s != null && res != null) {
                            s.voter.add(res.parse)
                            res.plateImage?.let { s.plateImages.put(res.parse.plate, it)?.recycle() }
                            val conf = s.voter.confirmed()
                            if (conf != null && s.assigned != conf) assignPlate(tid, s, conf)
                        } else {
                            res?.plateImage?.recycle()
                        }
                        Unit
                    }
                } finally { ocrBusy = false; crop.recycle() }
            } } catch (e: java.util.concurrent.RejectedExecutionException) { ocrBusy = false }
        }
    }

    private fun assignPlate(tid: Int, st: TS, plate: String) {
        val now = System.currentTimeMillis()
        val path = st.plateImages[plate]?.let { Captures.save(ctx, session, "p_${tid}_$now", it) }
        when (val o = manager.onPlate(tid, plate, 1f, path, now)) {
            is PlateOutcome.Merged -> { for (f in o.obsoleteFiles) Captures.delete(ctx, f) }
            else -> {}
        }
        st.assigned = plate
    }

    private fun finishTrack(id: Int, now: Long) {
        val st = states.remove(id)
        if (st != null) {
            if (st.assigned == null) st.voter.best()?.first?.let { assignPlate(id, st, it) }   // a single clean read is accepted once the vehicle has left
            st.plateImages.values.forEach { it.recycle() }
        }
        manager.onTrackLost(id, now)
        speed.forget(id)
    }

    /** Call when detection stops so every open record is closed and single-read plates are kept. */
    fun finish() = synchronized(lock) {
        val now = System.currentTimeMillis()
        for (id in states.keys.toList()) finishTrack(id, now)
        manager.finishAll(now)
    }

    fun close() {
        closed = true
        finish()
        worker.shutdown()
        reader?.close()
    }

    private fun crop(bmp: Bitmap, x1: Float, y1: Float, x2: Float, y2: Float, margin: Float): Bitmap? {
        val mw = (x2 - x1) * margin; val mh = (y2 - y1) * margin
        val l = (x1 - mw).toInt().coerceIn(0, bmp.width - 1); val t = (y1 - mh).toInt().coerceIn(0, bmp.height - 1)
        val r = (x2 + mw).toInt().coerceIn(l + 1, bmp.width); val b = (y2 + mh).toInt().coerceIn(t + 1, bmp.height)
        if (r - l < 8 || b - t < 8) return null
        return try { Bitmap.createBitmap(bmp, l, t, r - l, b - t) } catch (e: Exception) { null }
    }
}

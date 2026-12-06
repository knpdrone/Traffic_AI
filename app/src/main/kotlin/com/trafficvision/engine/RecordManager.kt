package com.trafficvision.engine

class VehicleRecord(
    var id: Long = 0,
    val sessionId: String,
    val trackId: Int,
    val ts: Long,
    var lastTs: Long,
    val vehicleType: String,
    var confidence: Float,
    var plate: String? = null,
    var plateConf: Float = 0f,
    var speedKmh: Float? = null,
    var limitKmh: Int? = null,
    var overspeed: Boolean = false,
    var lat: Double? = null,
    var lon: Double? = null,
    var vehicleImage: String? = null,
    var plateImage: String? = null,
    val source: String = "",
    val model: String = "",
)

interface RecordStore {
    fun insert(r: VehicleRecord): Long
    fun update(r: VehicleRecord)
    fun delete(id: Long)
    /** A record with this plate whose lastTs >= [sinceTs], other than [excludeId]. */
    fun findRecentByPlate(plate: String, sinceTs: Long, excludeId: Long): VehicleRecord?
}

sealed class PlateOutcome {
    object NoRecord : PlateOutcome()
    /** The plate was stored on this track's own record. */
    data class Assigned(val recordId: Long) : PlateOutcome()
    /** The track's record was merged into an earlier record of the same plate; [obsoleteFiles] can be deleted. */
    data class Merged(val intoId: Long, val obsoleteFiles: List<String>) : PlateOutcome()
}

/**
 * Keeps exactly one history row per physical vehicle: one row per track, updated in place, and merged into an earlier
 * row when the same plate re-appears within [mergeWindowMs] (e.g. after the tracker lost and re-found the vehicle).
 */
class RecordManager(private val store: RecordStore, private val mergeWindowMs: Long = 90_000L) {
    private val byTrack = HashMap<Int, VehicleRecord>()

    fun recordOf(trackId: Int): VehicleRecord? = byTrack[trackId]

    fun onConfirmed(rec: VehicleRecord): Long {
        rec.id = store.insert(rec)
        byTrack[rec.trackId] = rec
        return rec.id
    }

    fun onPlate(trackId: Int, plate: String, conf: Float, plateImage: String?, nowMs: Long): PlateOutcome {
        val rec = byTrack[trackId] ?: return PlateOutcome.NoRecord
        if (rec.plate == plate) return PlateOutcome.Assigned(rec.id)
        val existing = store.findRecentByPlate(plate, nowMs - mergeWindowMs, rec.id)
        if (existing != null) {
            existing.lastTs = maxOf(existing.lastTs, nowMs)
            if (existing.speedKmh == null && rec.speedKmh != null) {
                existing.speedKmh = rec.speedKmh; existing.limitKmh = rec.limitKmh; existing.overspeed = rec.overspeed
            }
            if (existing.plateImage == null && plateImage != null) existing.plateImage = plateImage
            if (existing.lat == null) { existing.lat = rec.lat; existing.lon = rec.lon }
            store.update(existing)
            store.delete(rec.id)
            val keep = setOfNotNull(existing.vehicleImage, existing.plateImage)
            val obsolete = listOfNotNull(rec.vehicleImage, rec.plateImage).filter { it !in keep }
            byTrack[trackId] = existing
            return PlateOutcome.Merged(existing.id, obsolete)
        }
        rec.plate = plate; rec.plateConf = conf
        if (plateImage != null) rec.plateImage = plateImage
        rec.lastTs = nowMs
        store.update(rec)
        return PlateOutcome.Assigned(rec.id)
    }

    fun onSpeed(trackId: Int, speedKmh: Float, limitKmh: Int?, overspeed: Boolean) {
        val rec = byTrack[trackId] ?: return
        rec.speedKmh = speedKmh; rec.limitKmh = limitKmh; rec.overspeed = overspeed
        store.update(rec)
    }

    fun onVehicleImage(trackId: Int, path: String) {
        val rec = byTrack[trackId] ?: return
        rec.vehicleImage = path
        store.update(rec)
    }

    fun onTrackLost(trackId: Int, nowMs: Long) {
        val rec = byTrack.remove(trackId) ?: return
        rec.lastTs = nowMs
        store.update(rec)
    }

    fun finishAll(nowMs: Long) { for (id in byTrack.keys.toList()) onTrackLost(id, nowMs) }
}

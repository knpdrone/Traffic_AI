package com.trafficvision.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.trafficvision.engine.Csv
import com.trafficvision.engine.RecordStore
import com.trafficvision.engine.Sql
import com.trafficvision.engine.VehicleRecord
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class CachedLimit(val kmh: Int?, val road: String?, val ts: Long)

class Db private constructor(private val appCtx: Context) : SQLiteOpenHelper(appCtx, NAME, null, VERSION), RecordStore {
    companion object {
        const val NAME = "traffic.db"
        const val VERSION = 1
        @Volatile private var inst: Db? = null
        fun get(ctx: Context): Db = inst ?: synchronized(this) { inst ?: Db(ctx.applicationContext).also { inst = it } }
    }

    override fun onCreate(db: SQLiteDatabase) { for (s in Sql.CREATE) db.execSQL(s) }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) { /* additive migrations go here; never drop data */ }

    private fun row(c: Cursor) = VehicleRecord(
        id = c.getLong(0), sessionId = c.getString(1), trackId = c.getInt(2), ts = c.getLong(3), lastTs = c.getLong(4),
        vehicleType = c.getString(5), confidence = if (c.isNull(6)) 0f else c.getFloat(6),
        plate = if (c.isNull(7)) null else c.getString(7), plateConf = if (c.isNull(8)) 0f else c.getFloat(8),
        speedKmh = if (c.isNull(9)) null else c.getFloat(9), limitKmh = if (c.isNull(10)) null else c.getInt(10),
        overspeed = c.getInt(11) != 0,
        lat = if (c.isNull(12)) null else c.getDouble(12), lon = if (c.isNull(13)) null else c.getDouble(13),
        vehicleImage = if (c.isNull(14)) null else c.getString(14), plateImage = if (c.isNull(15)) null else c.getString(15),
        source = c.getString(16) ?: "", model = c.getString(17) ?: "",
    )

    private fun query(sql: String, vararg args: String): List<VehicleRecord> {
        val out = ArrayList<VehicleRecord>()
        readableDatabase.rawQuery(sql, args).use { c -> while (c.moveToNext()) out.add(row(c)) }
        return out
    }

    private fun values(r: VehicleRecord) = ContentValues().apply {
        put("session_id", r.sessionId); put("track_id", r.trackId); put("ts", r.ts); put("last_ts", r.lastTs)
        put("vehicle_type", r.vehicleType); put("confidence", r.confidence)
        put("plate", r.plate); put("plate_conf", r.plateConf)
        put("speed_kmh", r.speedKmh); put("limit_kmh", r.limitKmh); put("overspeed", if (r.overspeed) 1 else 0)
        put("lat", r.lat); put("lon", r.lon)
        put("vehicle_image", r.vehicleImage); put("plate_image", r.plateImage)
        put("source", r.source); put("model", r.model)
    }

    // ---- RecordStore ----
    @Synchronized override fun insert(r: VehicleRecord): Long = writableDatabase.insertOrThrow("detections", null, values(r))
    @Synchronized override fun update(r: VehicleRecord) { writableDatabase.update("detections", values(r), "_id = ?", arrayOf(r.id.toString())) }
    @Synchronized override fun delete(id: Long) { writableDatabase.delete("detections", "_id = ?", arrayOf(id.toString())) }
    @Synchronized override fun findRecentByPlate(plate: String, sinceTs: Long, excludeId: Long): VehicleRecord? =
        query(Sql.FIND_RECENT, plate, sinceTs.toString(), excludeId.toString()).firstOrNull()

    // ---- History queries ----
    @Synchronized fun search(text: String, overspeedOnly: Boolean): List<VehicleRecord> {
        val q = com.trafficvision.engine.PlateText.normalize(text).ifEmpty { text.trim() }
        val like = "%$q%"
        return query(Sql.SEARCH, if (q.isEmpty()) "" else q, like, like, if (overspeedOnly) "1" else "0")
    }
    @Synchronized fun byPlate(plate: String): List<VehicleRecord> = query(Sql.BY_PLATE, plate)
    @Synchronized fun byId(id: Long): VehicleRecord? = query(Sql.BY_ID, id.toString()).firstOrNull()
    @Synchronized fun count(): Int = readableDatabase.rawQuery("SELECT COUNT(*) FROM detections", null).use { if (it.moveToFirst()) it.getInt(0) else 0 }
    @Synchronized fun allRecords(): List<VehicleRecord> = query(Sql.ALL)

    /** Deletes all rows. Photo files are removed by the caller. */
    @Synchronized fun clearAll() { writableDatabase.delete("detections", null, null) }

    // ---- speed-limit cache ----
    @Synchronized fun getLimit(key: String): CachedLimit? =
        readableDatabase.rawQuery(Sql.LIMIT_GET, arrayOf(key)).use { c ->
            if (c.moveToFirst()) CachedLimit(if (c.isNull(0)) null else c.getInt(0), c.getString(1), c.getLong(2)) else null
        }
    @Synchronized fun putLimit(key: String, kmh: Int?, road: String?) {
        writableDatabase.execSQL(Sql.LIMIT_PUT, arrayOf<Any?>(key, kmh, road, System.currentTimeMillis()))
    }

    fun dbFile(): File = appCtx.getDatabasePath(NAME)

    /** CSV of every record (photo paths are relative to the app's files folder). */
    fun exportCsv(dir: File): File {
        dir.mkdirs()
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val f = File(dir, "traffic_history_$stamp.csv")
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        f.bufferedWriter().use { w ->
            w.write("id,plate,vehicle_type,first_seen,last_seen,speed_kmh,limit_kmh,overspeed,lat,lon,confidence,vehicle_image,plate_image,session,track_id,source,model\n")
            for (r in allRecords()) {
                w.write(listOf(
                    r.id.toString(), Csv.esc(r.plate), Csv.esc(r.vehicleType), Csv.esc(fmt.format(Date(r.ts))), Csv.esc(fmt.format(Date(r.lastTs))),
                    r.speedKmh?.let { String.format(Locale.US, "%.1f", it) } ?: "", r.limitKmh?.toString() ?: "", if (r.overspeed) "yes" else "no",
                    r.lat?.toString() ?: "", r.lon?.toString() ?: "", String.format(Locale.US, "%.2f", r.confidence),
                    Csv.esc(r.vehicleImage), Csv.esc(r.plateImage), Csv.esc(r.sessionId), r.trackId.toString(), Csv.esc(r.source), Csv.esc(r.model),
                ).joinToString(",") + "\n")
            }
        }
        return f
    }
}

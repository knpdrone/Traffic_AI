package com.trafficvision.engine

/** All SQL in one pure file so it can be exercised against a real SQLite engine in tests. */
object Sql {
    val CREATE = listOf(
        """CREATE TABLE detections(
            _id INTEGER PRIMARY KEY AUTOINCREMENT,
            session_id TEXT NOT NULL, track_id INTEGER NOT NULL,
            ts INTEGER NOT NULL, last_ts INTEGER NOT NULL,
            vehicle_type TEXT NOT NULL, confidence REAL,
            plate TEXT, plate_conf REAL,
            speed_kmh REAL, limit_kmh INTEGER, overspeed INTEGER NOT NULL DEFAULT 0,
            lat REAL, lon REAL,
            vehicle_image TEXT, plate_image TEXT,
            source TEXT, model TEXT)""",
        "CREATE INDEX idx_det_plate ON detections(plate)",
        "CREATE INDEX idx_det_ts ON detections(ts)",
        "CREATE TABLE limit_cache(key TEXT PRIMARY KEY, kmh INTEGER, road TEXT, ts INTEGER NOT NULL)",
    )
    const val COLUMNS = "_id,session_id,track_id,ts,last_ts,vehicle_type,confidence,plate,plate_conf,speed_kmh,limit_kmh,overspeed,lat,lon,vehicle_image,plate_image,source,model"
    /** args: query text, like-pattern, like-pattern, overspeedOnly(0/1) */
    const val SEARCH = "SELECT $COLUMNS FROM detections WHERE (? = '' OR plate LIKE ? OR vehicle_type LIKE ?) AND (? = 0 OR overspeed = 1) ORDER BY ts DESC LIMIT 1000"
    const val BY_PLATE = "SELECT $COLUMNS FROM detections WHERE plate = ? ORDER BY ts DESC"
    const val BY_ID = "SELECT $COLUMNS FROM detections WHERE _id = ?"
    const val ALL = "SELECT $COLUMNS FROM detections ORDER BY ts DESC"
    const val FIND_RECENT = "SELECT $COLUMNS FROM detections WHERE plate = ? AND last_ts >= ? AND _id != ? ORDER BY last_ts DESC LIMIT 1"
    const val LIMIT_GET = "SELECT kmh, road, ts FROM limit_cache WHERE key = ?"
    const val LIMIT_PUT = "INSERT OR REPLACE INTO limit_cache(key,kmh,road,ts) VALUES(?,?,?,?)"
}

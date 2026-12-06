package com.trafficvision.core

import android.content.Context
import com.trafficvision.engine.Calibration
import com.trafficvision.engine.PlateMode

/** All user settings. The file/key names for the model switch match the original app ("settings"/"use_uvh"). */
class Prefs(ctx: Context) {
    private val sp = ctx.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private fun bool(k: String, d: Boolean) = sp.getBoolean(k, d)
    private fun int(k: String, d: Int) = sp.getInt(k, d)
    private fun float(k: String, d: Float) = sp.getFloat(k, d)

    var useUvh: Boolean
        get() = bool("use_uvh", false)
        set(v) = sp.edit().putBoolean("use_uvh", v).apply()
    var anprOn: Boolean
        get() = bool("anpr_on", true)
        set(v) = sp.edit().putBoolean("anpr_on", v).apply()
    var plateMode: PlateMode
        get() = if (int("plate_mode", 0) == 1) PlateMode.GENERIC else PlateMode.INDIAN
        set(v) = sp.edit().putInt("plate_mode", if (v == PlateMode.GENERIC) 1 else 0).apply()
    var onlineLimit: Boolean
        get() = bool("online_limit", true)
        set(v) = sp.edit().putBoolean("online_limit", v).apply()
    /** 0 = automatic (GPS + map data). */
    var manualLimit: Int
        get() = int("manual_limit", 0)
        set(v) = sp.edit().putInt("manual_limit", v).apply()
    var toleranceKmh: Int
        get() = int("tolerance_kmh", 0)
        set(v) = sp.edit().putInt("tolerance_kmh", v).apply()
    var soundOn: Boolean
        get() = bool("sound_on", true)
        set(v) = sp.edit().putBoolean("sound_on", v).apply()
    var vibrateOn: Boolean
        get() = bool("vibrate_on", true)
        set(v) = sp.edit().putBoolean("vibrate_on", v).apply()
    var mergeWindowSec: Int
        get() = int("merge_window_sec", 90)
        set(v) = sp.edit().putInt("merge_window_sec", v).apply()

    var calibrated: Boolean
        get() = bool("cal_done", false)
        private set(v) = sp.edit().putBoolean("cal_done", v).apply()
    val calibration: Calibration
        get() = Calibration(float("cal_a", 0.40f), float("cal_b", 0.70f), float("cal_dist", 10f))

    fun saveCalibration(c: Calibration) {
        sp.edit().putFloat("cal_a", c.lineA).putFloat("cal_b", c.lineB).putFloat("cal_dist", c.distanceM).apply()
        calibrated = true
    }
    fun resetCalibration() { sp.edit().remove("cal_a").remove("cal_b").remove("cal_dist").putBoolean("cal_done", false).apply() }
}

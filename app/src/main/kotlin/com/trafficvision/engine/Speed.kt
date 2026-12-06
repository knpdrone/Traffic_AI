package com.trafficvision.engine

/**
 * Two-line speed calibration. [lineA]/[lineB] are fractions (0..1) of the frame height; [distanceM] is the real-world
 * distance along the road between the two lines. A vehicle's ground-contact point (bottom of its box) is timed between them.
 */
data class Calibration(val lineA: Float, val lineB: Float, val distanceM: Float) {
    val valid: Boolean get() = distanceM > 0.5f && kotlin.math.abs(lineA - lineB) > 0.03f
}

class SpeedEstimator(var calibration: Calibration, private val minDtMs: Long = 80, private val maxKmh: Float = 300f) {
    private class S {
        var lastY = Float.NaN; var lastT = 0L
        var tA = -1.0; var tB = -1.0
        var speed: Float? = null
    }
    private val states = HashMap<Int, S>()

    /**
     * Feed the vehicle's ground-point y (pixels) at frame time [tMs]. Returns the speed in km/h exactly once,
     * the moment the vehicle has crossed both lines; otherwise null. Direction-independent.
     */
    fun update(trackId: Int, groundY: Float, frameH: Int, tMs: Long): Float? {
        if (!calibration.valid || frameH <= 0) return null
        val s = states.getOrPut(trackId) { S() }
        if (s.speed != null) { s.lastY = groundY; s.lastT = tMs; return null }
        if (!s.lastY.isNaN() && tMs > s.lastT) {
            val ya = calibration.lineA * frameH
            val yb = calibration.lineB * frameH
            if (s.tA < 0) crossing(s.lastY, groundY, ya, s.lastT, tMs)?.let { s.tA = it }
            if (s.tB < 0) crossing(s.lastY, groundY, yb, s.lastT, tMs)?.let { s.tB = it }
            if (s.tA >= 0 && s.tB >= 0) {
                val dt = kotlin.math.abs(s.tB - s.tA)
                if (dt >= minDtMs) {
                    val kmh = (calibration.distanceM / (dt / 1000.0) * 3.6).toFloat()
                    if (kmh in 1f..maxKmh) { s.speed = kmh; s.lastY = groundY; s.lastT = tMs; return kmh }
                }
                // implausible (e.g. tracker jump): forget the crossings and wait for a clean pass
                s.tA = -1.0; s.tB = -1.0
            }
        }
        s.lastY = groundY; s.lastT = tMs
        return null
    }

    private fun crossing(y0: Float, y1: Float, line: Float, t0: Long, t1: Long): Double? {
        if (y0 == y1) return null
        val lo = minOf(y0, y1); val hi = maxOf(y0, y1)
        if (line < lo || line > hi) return null
        val f = (line - y0).toDouble() / (y1 - y0).toDouble()
        return t0 + f * (t1 - t0)
    }

    fun speedOf(trackId: Int): Float? = states[trackId]?.speed
    fun forget(trackId: Int) { states.remove(trackId) }
}

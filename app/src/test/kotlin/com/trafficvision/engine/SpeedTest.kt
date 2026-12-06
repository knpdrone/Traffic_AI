package com.trafficvision.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class SpeedTest {
    private val cal = Calibration(0.4f, 0.7f, 12f)          // lines 300 px apart on a 1000 px frame = 12 m
    private fun run(kmh: Double, fps: Int, down: Boolean = true, id: Int = 1, est: SpeedEstimator = SpeedEstimator(cal)): Float? {
        val pxPerSec = 300.0 / (12.0 / (kmh / 3.6))
        val dt = 1000L / fps
        var result: Float? = null
        var t = 0L
        while (t <= 6000) {
            val y = if (down) 100.0 + pxPerSec * t / 1000.0 else 950.0 - pxPerSec * t / 1000.0
            if (y in 0.0..1000.0) est.update(id, y.toFloat(), 1000, t)?.let { result = it }
            t += dt
        }
        return result
    }

    @Test fun accurateAcrossFrameRatesAndDirections() {
        for (kmh in listOf(20.0, 50.0, 90.0)) for (fps in listOf(3, 5, 10, 25)) for (down in listOf(true, false)) {
            val r = run(kmh, fps, down)
            assertNotNull("no speed at $kmh/$fps", r)
            assertEquals("kmh=$kmh fps=$fps down=$down", kmh, r!!.toDouble(), kmh * 0.02)
        }
    }

    @Test fun reportedOnlyOncePerVehicle() {
        val est = SpeedEstimator(cal); var n = 0
        var t = 0L
        while (t < 6000) { if (est.update(7, (100 + 0.3 * t).toFloat(), 1000, t) != null) n++; t += 100 }
        assertEquals(1, n)
    }

    @Test fun noSpeedWithoutBothLinesOrWithInvalidCalibration() {
        val est = SpeedEstimator(cal)
        var t = 0L; var got: Float? = null
        while (t < 1000) { est.update(1, (100 + 0.3 * t).toFloat(), 1000, t)?.let { got = it }; t += 100 }   // reaches only y=400
        assertNull(got)
        val bad = SpeedEstimator(Calibration(0.5f, 0.5f, 10f))
        assertNull(run(50.0, 10, est = bad))
    }

    @Test fun separateVehiclesAreIndependent() {
        val est = SpeedEstimator(cal)
        val a = run(40.0, 10, id = 1, est = est); val b = run(80.0, 10, id = 2, est = est)
        assertEquals(40.0, a!!.toDouble(), 1.0); assertEquals(80.0, b!!.toDouble(), 2.0)
    }
}

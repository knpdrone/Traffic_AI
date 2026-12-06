package com.trafficvision.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SpeedLimitTest {
    @Test fun parsesMaxspeedTags() {
        assertEquals(50, SpeedLimit.parseMaxspeed("50")); assertEquals(50, SpeedLimit.parseMaxspeed(" 50 km/h "))
        assertEquals(48, SpeedLimit.parseMaxspeed("30 mph")); assertEquals(105, SpeedLimit.parseMaxspeed("65 mph"))
        assertNull(SpeedLimit.parseMaxspeed("none")); assertNull(SpeedLimit.parseMaxspeed("IN:urban")); assertNull(SpeedLimit.parseMaxspeed("walk"))
        assertNull(SpeedLimit.parseMaxspeed("50;60")); assertNull(SpeedLimit.parseMaxspeed(null)); assertNull(SpeedLimit.parseMaxspeed("0"))
    }

    private fun way(name: String, tags: String, vararg pts: Pair<Double, Double>) =
        """{"type":"way","tags":{"name":"$name"$tags},"geometry":[${pts.joinToString(",") { """{"lat":${it.first},"lon":${it.second}}""" }}]}"""

    @Test fun picksTheNearestRoadNotTheFastestOne() {
        val lat = 12.9716; val lon = 77.5946
        val near = way("Local St", ""","maxspeed":"30"""", lat + 0.00005 to lon - 0.001, lat + 0.00005 to lon + 0.001)    // about 5 m away
        val far = way("Highway", ""","maxspeed":"80"""", lat + 0.0003 to lon - 0.001, lat + 0.0003 to lon + 0.001)      // about 33 m away
        val r = SpeedLimit.fromOverpass("""{"elements":[$far,$near]}""", lat, lon)
        assertEquals(30, r.kmh); assertEquals("Local St", r.road)
    }

    @Test fun nearestRoadWithoutMaxspeedGivesNoGuess() {
        val lat = 12.9716; val lon = 77.5946
        val near = way("Lane", "", lat + 0.00005 to lon - 0.001, lat + 0.00005 to lon + 0.001)
        val far = way("Highway", ""","maxspeed":"80"""", lat + 0.0003 to lon - 0.001, lat + 0.0003 to lon + 0.001)
        assertNull(SpeedLimit.fromOverpass("""{"elements":[$near,$far]}""", lat, lon).kmh)
    }

    @Test fun emptyOrBadResponsesAreSafe() {
        assertNull(SpeedLimit.fromOverpass("""{"elements":[]}""", 1.0, 1.0).kmh)
        assertNull(SpeedLimit.fromOverpass("""{"remark":"timeout"}""", 1.0, 1.0).kmh)
    }

    @Test fun cacheKeyIsStableNearbyAndDistinctFarAway() {
        val k = SpeedLimit.cacheKey(12.97160, 77.59460)
        assertEquals(k, SpeedLimit.cacheKey(12.97162, 77.59461))
        assertNotEquals(k, SpeedLimit.cacheKey(12.9730, 77.5946))
    }

    @Test fun queryContainsPointAndRadius() {
        val q = SpeedLimit.buildQuery(12.5, 77.5, 40)
        assert(q.contains("around:40,12.5,77.5") && q.endsWith("out tags geom;"))
    }
}

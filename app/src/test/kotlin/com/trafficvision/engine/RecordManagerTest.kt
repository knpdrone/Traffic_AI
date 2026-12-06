package com.trafficvision.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RecordManagerTest {
    private class FakeStore : RecordStore {
        val rows = LinkedHashMap<Long, VehicleRecord>(); var next = 1L; var inserts = 0
        override fun insert(r: VehicleRecord): Long { inserts++; rows[next] = r; return next++ }
        override fun update(r: VehicleRecord) { rows[r.id] = r }
        override fun delete(id: Long) { rows.remove(id) }
        override fun findRecentByPlate(plate: String, sinceTs: Long, excludeId: Long) =
            rows.values.firstOrNull { it.plate == plate && it.id != excludeId && it.lastTs >= sinceTs }
    }
    private fun rec(track: Int, ts: Long) = VehicleRecord(sessionId = "S", trackId = track, ts = ts, lastTs = ts, vehicleType = "car", confidence = 0.9f,
        vehicleImage = "captures/S/v_$track.jpg")

    @Test fun oneRowPerTrackEvenWithManyUpdates() {
        val s = FakeStore(); val m = RecordManager(s)
        m.onConfirmed(rec(1, 1000))
        repeat(20) { m.onPlate(1, "MH12AB1234", 1f, "captures/S/p1.jpg", 2000L + it); m.onSpeed(1, 55f, 50, true) }
        assertEquals(1, s.inserts); assertEquals(1, s.rows.size)
        val r = s.rows.values.single()
        assertEquals("MH12AB1234", r.plate); assertEquals(55f, r.speedKmh!!, 0f); assertTrue(r.overspeed)
    }

    @Test fun sameVehicleReacquiredWithinWindowIsMerged() {
        val s = FakeStore(); val m = RecordManager(s, 90_000)
        m.onConfirmed(rec(1, 1000)); m.onPlate(1, "KA01AB1234", 1f, "captures/S/p1.jpg", 1500)
        m.onTrackLost(1, 5000)
        m.onConfirmed(rec(2, 20_000))                       // tracker re-found it under a new id
        m.onSpeed(2, 62f, 50, true)
        val out = m.onPlate(2, "KA01AB1234", 1f, "captures/S/p2.jpg", 21_000)
        assertTrue(out is PlateOutcome.Merged)
        assertEquals(1, s.rows.size)
        val r = s.rows.values.single()
        assertEquals(62f, r.speedKmh!!, 0f)                 // speed carried over to the surviving row
        assertEquals("captures/S/p1.jpg", r.plateImage)
        assertTrue((out as PlateOutcome.Merged).obsoleteFiles.contains("captures/S/v_2.jpg"))
        assertTrue(!out.obsoleteFiles.contains("captures/S/v_1.jpg"))
        m.onSpeed(2, 70f, 50, true)                         // later updates for track 2 hit the merged row
        assertEquals(70f, s.rows.values.single().speedKmh!!, 0f)
    }

    @Test fun samePlateOutsideWindowIsAnotherVisit() {
        val s = FakeStore(); val m = RecordManager(s, 90_000)
        m.onConfirmed(rec(1, 1000)); m.onPlate(1, "KA01AB1234", 1f, null, 1500); m.onTrackLost(1, 2000)
        m.onConfirmed(rec(2, 500_000)); m.onPlate(2, "KA01AB1234", 1f, null, 500_100)
        assertEquals(2, s.rows.size)
    }

    @Test fun differentPlatesNeverMerge() {
        val s = FakeStore(); val m = RecordManager(s)
        m.onConfirmed(rec(1, 1000)); m.onPlate(1, "KA01AB1234", 1f, null, 1100)
        m.onConfirmed(rec(2, 1200)); m.onPlate(2, "MH12AB9999", 1f, null, 1300)
        assertEquals(2, s.rows.size)
    }

    @Test fun unknownTrackIsIgnored() {
        val m = RecordManager(FakeStore())
        assertTrue(m.onPlate(99, "X", 1f, null, 0) is PlateOutcome.NoRecord)
        assertNull(m.recordOf(99))
    }
}

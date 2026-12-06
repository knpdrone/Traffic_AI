package com.trafficvision.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackerTest {
    private fun box(cx: Float, cy: Float, w: Float = 100f, h: Float = 60f, cls: Int = 0, conf: Float = 0.8f) =
        Det(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2, cls, conf)

    @Test fun twoVehiclesKeepStableIdsAndAreCountedOnce() {
        val tr = Tracker()
        val idsA = HashSet<Int>(); val idsB = HashSet<Int>()
        for (f in 0 until 40) {
            val dets = ArrayList<Det>()
            val aMissing = f in 20..22               // detector drops vehicle A for three frames
            if (!aMissing) dets.add(box(100f + 8f * f, 200f))
            dets.add(box(700f - 8f * f, 400f, cls = 4))
            tr.update(dets)
            for (t in tr.visibleTracks()) if (t.cy < 300f) idsA.add(t.id) else idsB.add(t.id)
        }
        assertEquals("vehicle A must keep one id", 1, idsA.size)
        assertEquals("vehicle B must keep one id", 1, idsB.size)
        assertEquals(2, tr.totalCount)
        assertEquals(1, tr.counts[0]); assertEquals(1, tr.counts[4])
    }

    @Test fun confirmationNeedsThreeHitsOrTwoConfidentHits() {
        val tr = Tracker()
        assertTrue(tr.update(listOf(box(100f, 100f, conf = 0.4f))).isEmpty())
        assertTrue(tr.update(listOf(box(102f, 100f, conf = 0.4f))).isEmpty())
        assertEquals(1, tr.update(listOf(box(104f, 100f, conf = 0.4f))).size)
        val tr2 = Tracker()
        tr2.update(listOf(box(100f, 100f, conf = 0.9f)))
        assertEquals(1, tr2.update(listOf(box(102f, 100f, conf = 0.9f))).size)
    }

    @Test fun lostTracksAreReportedOnceAfterMaxMissed() {
        val tr = Tracker()
        for (f in 0 until 5) tr.update(listOf(box(100f + f, 100f)))
        var removedTotal = 0
        for (f in 0 until 12) { tr.update(emptyList()); removedTotal += tr.removed.size }
        assertEquals(1, removedTotal)
        assertTrue(tr.tracks.isEmpty())
    }

    @Test fun classIsDecidedByVotingNotByLastFrame() {
        val tr = Tracker()
        for (f in 0 until 6) tr.update(listOf(box(100f + 3 * f, 100f, cls = 0, conf = 0.8f)))
        tr.update(listOf(box(120f, 100f, cls = 4, conf = 0.4f)))   // one noisy frame
        assertEquals(0, tr.tracks[0].cls)
    }
}

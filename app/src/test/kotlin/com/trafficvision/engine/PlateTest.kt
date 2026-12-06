package com.trafficvision.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlateTest {
    private fun ind(s: String) = PlateText.parse(s, PlateMode.INDIAN)?.plate

    @Test fun cleanPlatesAndSpacing() {
        assertEquals("MH12AB1234", ind("MH12AB1234"))
        assertEquals("MH12AB1234", ind("MH 12 AB 1234"))
        assertEquals("KA01AB1234", ind("ka-01-ab-1234"))
        assertEquals("DL1CAB1234", ind("DL1CAB1234"))
        assertEquals("TN09A1234", ind("TN09A1234"))
        assertEquals("22BH1234AA", ind("22BH1234AA"))
    }

    @Test fun fixesCommonOcrConfusions() {
        assertEquals("MH12AB1234", ind("MHI2AB1234"))   // I -> 1
        assertEquals("KA01AB1234", ind("KAO1AB1234"))   // O -> 0
        assertEquals("MH12AB1234", ind("MH12A81234"))   // 8 -> B inside the letter slot
    }

    @Test fun findsPlateInsideSurroundingText() {
        assertEquals("KA01AB1234", ind("IND KA01AB1234 SAFE DRIVE"))
    }

    @Test fun rejectsNonPlates() {
        assertNull(ind("HELLO WORLD")); assertNull(ind("SALE 50 OFF")); assertNull(ind("XX12AB1234")); assertNull(ind("1234"))
        assertNull(ind("MH12"))
    }

    @Test fun genericMode() {
        assertEquals("ABC1234", PlateText.parse("abc 1234", PlateMode.GENERIC)?.plate)
        assertNull(PlateText.parse("12", PlateMode.GENERIC)); assertNull(PlateText.parse("HELLO", PlateMode.GENERIC))
    }

    @Test fun votingPicksMajorityAndConfirmsAfterTwoReads() {
        val v = PlateVoter()
        assertNull(v.confirmed())
        v.add(PlateParse("MH12AB1234", 1f)); assertNull(v.confirmed())
        v.add(PlateParse("MH12AB1284", 1f))                   // one misread
        v.add(PlateParse("MH12AB1234", 1f))
        assertEquals("MH12AB1234", v.confirmed())
        assertEquals(2, v.best()!!.second)
    }
}

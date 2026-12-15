package com.example.timeback.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VersionComparatorTest {

    @Test
    fun comparesSemanticTagsProperly() {
        assertTrue(VersionComparator.isNewer("v1.0.1", "1.0"))
        assertTrue(VersionComparator.isNewer("v1.1.0", "1.0.9"))
        assertTrue(VersionComparator.isNewer("2.0", "1.9.9"))
        assertFalse(VersionComparator.isNewer("v1.0.0", "1.0"))
        assertFalse(VersionComparator.isNewer("0.9.9", "1.0"))
        assertEquals(0, VersionComparator.compare("V1.2.0", "1.2"))
    }
}

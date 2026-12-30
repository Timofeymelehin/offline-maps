package com.offlinemaps.core

import com.offlinemaps.core.update.SemVerComparator
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SemVerComparatorTest {

    @Test
    fun detectsNewerPatchMinorAndMajorVersions() {
        assertTrue(SemVerComparator.isNewer("v1.0.1", "1.0.0"))
        assertTrue(SemVerComparator.isNewer("1.2.0", "1.1.9"))
        assertTrue(SemVerComparator.isNewer("V2.0", "1.9.9"))
    }

    @Test
    fun rejectsEqualOrOlderVersions() {
        assertFalse(SemVerComparator.isNewer("v1.0.0", "1.0.0"))
        assertFalse(SemVerComparator.isNewer("1.0.0", "1.0.1"))
        assertFalse(SemVerComparator.isNewer("0.9.5", "1.0.0"))
    }

    @Test
    fun handlesPreReleaseSuffixesSafely() {
        assertTrue(SemVerComparator.isNewer("v1.1.0-beta1", "1.0.5"))
        assertFalse(SemVerComparator.isNewer("v1.0.0-rc1", "1.0.0"))
    }
}

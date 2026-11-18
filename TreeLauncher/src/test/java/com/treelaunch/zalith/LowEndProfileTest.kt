package com.treelaunch.zalith

import com.treelaunch.zalith.feature.performance.LowEndProfile
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LowEndProfileTest {
    @Test
    fun `four gigabyte and smaller devices get the profile`() {
        assertTrue(LowEndProfile.isLowEnd(2L * 1024 * 1024 * 1024))
        assertTrue(LowEndProfile.isLowEnd(4L * 1024 * 1024 * 1024))
    }

    @Test
    fun `bigger devices keep their existing defaults`() {
        assertFalse(LowEndProfile.isLowEnd(6L * 1024 * 1024 * 1024))
        assertFalse(LowEndProfile.isLowEnd(0))
    }
}

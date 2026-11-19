package com.treelaunch.zalith

import com.treelaunch.zalith.launch.lowPauseGcArgs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LowPauseGcArgsTest {
    @Test
    fun javaEightGetsNoCompactStrings() {
        val args = lowPauseGcArgs(8, 1144)
        assertTrue(args.contains("-XX:+UseG1GC"))
        assertTrue(args.contains("-XX:MaxGCPauseMillis=100"))
        assertTrue(args.contains("-XX:G1HeapRegionSize=16M"))
        assertFalse(args.contains("-XX:+CompactStrings"))
    }

    @Test
    fun modernJavaGetsCompactStrings() {
        assertTrue(lowPauseGcArgs(17, 1536).contains("-XX:+CompactStrings"))
    }

    @Test
    fun smallHeapsSkipTheRegionSizeFlag() {
        assertFalse(lowPauseGcArgs(17, 656).contains("-XX:G1HeapRegionSize=16M"))
    }

    @Test
    fun oldJavaGetsNoG1Flags() {
        assertEquals(emptyList<String>(), lowPauseGcArgs(8 - 1, 1144))
    }
}

package com.treelaunch.zalith

import com.treelaunch.zalith.launch.LaunchGame
import org.junit.Assert.assertEquals
import org.junit.Test

/** The FPS cap must be written before launch and must never clobber an in-game choice. */
class LaunchGameFrameRateTest {
    @Test
    fun `cap is disabled by default`() {
        val lines = listOf("fullscreen:true")
        assertEquals(lines, LaunchGame.frameRateEntries(lines, 0))
    }

    @Test
    fun `both minecraft key spellings are added`() {
        val result = LaunchGame.frameRateEntries(listOf("fullscreen:true"), 30)
        assertEquals(listOf("fullscreen:true", "maxFps:30", "frameRate:30"), result)
    }

    @Test
    fun `an existing in-game value is never overwritten`() {
        val lines = listOf("maxFps:120", "frameRate:120")
        assertEquals(lines, LaunchGame.frameRateEntries(lines, 30))
    }

    @Test
    fun `a partially present key set is completed`() {
        val result = LaunchGame.frameRateEntries(listOf("maxFps:60"), 30)
        assertEquals(listOf("maxFps:60", "frameRate:30"), result)
    }
}

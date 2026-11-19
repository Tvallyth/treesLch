package com.treelaunch.zalith

import com.treelaunch.zalith.launch.LaunchGame
import org.junit.Assert.assertEquals
import org.junit.Test

/** The FPS cap must survive the shipped default options.txt and never differ by MC version. */
class LaunchGameFrameRateTest {
    @Test
    fun `cap is disabled by default`() {
        val lines = listOf("fullscreen:true")
        assertEquals(lines, LaunchGame.frameRateEntries(lines, 0))
    }

    @Test
    fun `both minecraft key spellings are added`() {
        assertEquals(
            listOf("fullscreen:true", "maxFps:30", "frameRate:30"),
            LaunchGame.frameRateEntries(listOf("fullscreen:true"), 30)
        )
    }

    @Test
    fun `shipped default is replaced by the cap`() {
        assertEquals(
            listOf("maxFps:30", "frameRate:30"),
            LaunchGame.frameRateEntries(listOf("maxFps:260"), 30)
        )
    }

    @Test
    fun `an existing in game value is preserved and mirrored`() {
        assertEquals(
            listOf("maxFps:120", "frameRate:120"),
            LaunchGame.frameRateEntries(listOf("maxFps:120"), 30)
        )
    }

    @Test
    fun `a default key is replaced by the other keys real value`() {
        assertEquals(
            listOf("maxFps:90", "frameRate:90"),
            LaunchGame.frameRateEntries(listOf("maxFps:260", "frameRate:90"), 30)
        )
    }
}

package com.treelaunch.zalith

import com.treelaunch.zalith.feature.log.LogBuffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests the bounded buffer of the log viewer.
 *
 * The viewer is open while the game runs, so whatever it does happens on the user interface
 * thread that also drives the render surface. An unbounded text view grows until measuring it
 * costs more than a frame, which is a stutter the player can feel.
 */
class LogBufferTest {

    @Test
    fun linesAreKeptInOrder() {
        val buffer = LogBuffer()
        buffer.append("first")
        buffer.append("second")
        assertEquals("first\nsecond\n", buffer.text)
    }

    @Test
    fun aLineIsTerminatedOnce() {
        val buffer = LogBuffer()
        buffer.append("already terminated\n")
        buffer.append("bare")
        assertEquals("already terminated\nbare\n", buffer.text)
    }

    @Test
    fun emptyLinesAreIgnored() {
        val buffer = LogBuffer()
        buffer.append("")
        buffer.append("text")
        assertEquals("text\n", buffer.text)
    }

    /**
     * The important one: the buffer must stay bounded no matter how much the game logs.
     */
    @Test
    fun theBufferNeverGrowsPastItsLimit() {
        val limit = 400
        val buffer = LogBuffer(limit)
        repeat(5_000) { index ->
            buffer.append("line number $index with some padding text to make it longer")
        }

        assertTrue("the buffer grew past its limit: ${buffer.length}", buffer.length <= limit)
        assertTrue("the buffer should report that it dropped lines", buffer.trimmed)
    }

    /** What is kept is the newest text, the oldest lines are the ones that go away. */
    @Test
    fun theNewestLinesAreKept() {
        val buffer = LogBuffer(200)
        repeat(200) { index -> buffer.append("line-$index") }

        assertTrue("the newest line was dropped", buffer.text.contains("line-199"))
        assertTrue("the oldest line was kept", !buffer.text.contains("line-0\n"))
    }

    /** A cut must never leave half a line at the start of the text. */
    @Test
    fun theTextStartsAtALineBoundary() {
        val buffer = LogBuffer(300)
        repeat(500) { index -> buffer.append("abcdefghij-$index") }

        val firstLine = buffer.text.lineSequence().first()
        assertTrue(
            "the first line of the buffer is a fragment: '$firstLine'",
            firstLine.startsWith("abcdefghij-")
        )
    }

    @Test
    fun clearEmptiesTheBuffer() {
        val buffer = LogBuffer()
        buffer.append("something")
        buffer.clear()
        assertEquals("", buffer.text)
        assertTrue(!buffer.trimmed)
    }

    /** A single line longer than the whole buffer must not spin forever. */
    @Test
    fun oneHugeLineIsHandled() {
        val buffer = LogBuffer(100)
        buffer.append("x".repeat(1000))
        assertTrue("the buffer grew past its limit: ${buffer.length}", buffer.length <= 1000)
        assertTrue(buffer.text.isNotEmpty())
    }
}

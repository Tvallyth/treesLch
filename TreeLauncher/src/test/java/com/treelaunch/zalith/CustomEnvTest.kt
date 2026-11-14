package com.treelaunch.zalith

import com.treelaunch.zalith.utils.CustomEnvParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Tests the parser of `custom_env.txt`.
 *
 * The file is written by the user and every line of it is read right before the game starts. A
 * single malformed line must never be able to stop the launch, because the user would only see
 * "the game did not start" with no way to guess that a stray line in a text file is the cause.
 */
class CustomEnvTest {

    @get:Rule
    val folder = TemporaryFolder()

    private fun parse(content: String): Map<String, String> {
        val map = HashMap<String, String>()
        CustomEnvParser.parse(content.lines(), map)
        return map
    }

    @Test
    fun aWellFormedFileIsRead() {
        val env = parse("FOO=bar\nBAZ=1\n")
        assertEquals("bar", env["FOO"])
        assertEquals("1", env["BAZ"])
    }

    /**
     * A line without `=` used to reach `substring(0, -1)` and throw, which aborted the launch.
     */
    @Test
    fun aLineWithoutAnEqualsSignDoesNotStopTheLaunch() {
        val env = parse("FOO=bar\nthis line has no equals sign\nBAZ=1\n")
        assertEquals("bar", env["FOO"])
        assertEquals("1", env["BAZ"])
    }

    @Test
    fun anEmptyFileIsFine() {
        assertTrue(parse("").isEmpty())
    }

    @Test
    fun blankLinesAndCommentsAreIgnored() {
        val env = parse("\n\n# a comment\nFOO=bar\n\n")
        assertEquals("bar", env["FOO"])
        assertNull(env["# a comment"])
        assertEquals(1, env.size)
    }

    /** A value may contain `=`, only the first one separates the name from the value. */
    @Test
    fun aValueMayContainAnEqualsSign() {
        val env = parse("ARGS=-Dfoo=bar\n")
        assertEquals("-Dfoo=bar", env["ARGS"])
    }

    /** Windows style line endings are common in a file the user may have edited on a PC. */
    @Test
    fun windowsLineEndingsAreHandled() {
        val env = parse("FOO=bar\r\nBAZ=1\r\n")
        assertEquals("bar", env["FOO"])
        assertEquals("1", env["BAZ"])
    }

    /** A line that starts with `=` names nothing, it has to be skipped and not crash. */
    @Test
    fun aLineStartingWithAnEqualsSignIsSkipped() {
        val env = parse("=oops\nFOO=bar\n")
        assertEquals("bar", env["FOO"])
        assertEquals(1, env.size)
    }

    /** A value may be empty, which is a legitimate way to unset a variable. */
    @Test
    fun anEmptyValueIsKept() {
        val env = parse("FOO=\n")
        assertEquals("", env["FOO"])
    }

    /** The real file entry point: a missing file leaves the environment untouched. */
    @Test
    fun aMissingFileChangesNothing() {
        val map = HashMap<String, String>()
        map["KEEP"] = "1"
        CustomEnvParser.read(File(folder.root, "does-not-exist.txt"), map)
        assertEquals("1", map["KEEP"])
        assertEquals(1, map.size)
    }

    /** The real file entry point: a present file is read and merged. */
    @Test
    fun anExistingFileIsMerged() {
        val file = folder.newFile("custom_env.txt")
        file.writeText("FOO=bar\nbroken line\n")
        val map = HashMap<String, String>()
        map["KEEP"] = "1"
        CustomEnvParser.read(file, map)
        assertEquals("1", map["KEEP"])
        assertEquals("bar", map["FOO"])
    }
}

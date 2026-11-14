package com.treelaunch.zalith.utils

import java.io.File

/**
 * Reads `custom_env.txt`, the file where the user can add environment variables for the game.
 *
 * The file is written by hand, so it has to survive everything a hand written file contains:
 * blank lines, comments, missing separators, Windows line endings. A single bad line used to
 * throw and abort the whole launch, which the user could only see as "the game does not start",
 * so every line is now parsed on its own and a bad line is simply skipped.
 *
 * The parser is kept apart from the launcher so that it can be tested without loading the
 * native libraries the launcher needs.
 */
object CustomEnvParser {

    /**
     * Fills [target] with the variables of [file].
     *
     * A missing or unreadable file leaves [target] untouched, exactly like an empty one.
     */
    @JvmStatic
    fun read(file: File, target: MutableMap<String, String>) {
        if (!file.exists() || !file.isFile) return
        val lines = try {
            file.readLines()
        } catch (e: Exception) {
            return
        }
        parse(lines, target)
    }

    /** Fills [target] with the variables of [lines]. */
    @JvmStatic
    fun parse(lines: List<String>, target: MutableMap<String, String>) {
        for (raw in lines) {
            // `readLines` already drops the line endings, but a file written on Windows can
            // still carry a stray carriage return when it was not split properly.
            val line = raw.trimEnd('\r')
            val trimmed = line.trim()
            if (trimmed.isEmpty()) continue
            if (trimmed.startsWith("#")) continue

            val separator = line.indexOf('=')
            // A line without a separator, or one that starts with it, cannot name a variable.
            if (separator <= 0) continue

            val name = line.substring(0, separator).trim()
            if (name.isEmpty()) continue
            // Only the first separator splits, a value is allowed to contain `=` as well.
            target[name] = line.substring(separator + 1)
        }
    }
}

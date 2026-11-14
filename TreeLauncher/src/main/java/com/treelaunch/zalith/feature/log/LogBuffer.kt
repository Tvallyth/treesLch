package com.treelaunch.zalith.feature.log

/**
 * Holds the text shown in the log viewer.
 *
 * The game writes a log line for almost everything it does, and the viewer used to append every
 * single one of them to a `TextView`. A `TextView` with a few hundred thousand lines is slow to
 * measure and to draw, and the cost is paid on the user interface thread, which is the same
 * thread that feeds the render surface. The result was a visible stutter while the log was open.
 *
 * The buffer therefore keeps only the newest lines and drops the oldest ones, so the amount of
 * text the view has to handle stays constant no matter how long the game runs.
 *
 * This class is deliberately free of Android types so that the trimming can be tested.
 */
class LogBuffer(private val maxChars: Int = DEFAULT_MAX_CHARS) {

    companion object {
        /**
         * How much text is kept.
         *
         * A full log line is roughly 80 characters, so this holds around six thousand lines,
         * which is far more than a user can read in the viewer and small enough to draw quickly.
         */
        const val DEFAULT_MAX_CHARS = 512 * 1024

        /** Marks the place where older lines were dropped. */
        private const val TRIM_MARKER = "... older lines hidden ...\n"
    }

    private val builder = StringBuilder()

    /** True when at least one line had to be dropped. */
    var trimmed: Boolean = false
        private set

    /** The text to show. */
    val text: String
        get() = builder.toString()

    /** How many characters are currently held. */
    val length: Int
        get() = builder.length

    /** Appends one line of text, dropping the oldest lines when the buffer is full. */
    fun append(line: String) {
        if (line.isEmpty()) return
        builder.append(line)
        // Every line ends with a newline in the viewer, otherwise two lines would run together.
        if (!line.endsWith('\n')) builder.append('\n')
        trimIfNeeded()
    }

    /** Clears the buffer, for example when the viewer is closed. */
    fun clear() {
        builder.setLength(0)
        trimmed = false
    }

    private fun trimIfNeeded() {
        if (builder.length <= maxChars) return

        // Everything before this index is a candidate for removal.
        val keepFrom = builder.length - maxChars
        if (keepFrom <= 0) return

        // Cut at a line boundary so the text never starts in the middle of a line, but never
        // past the last character: a single line longer than the whole buffer has no boundary
        // to cut at, and cutting at its terminator would drop the line completely.
        val boundary = builder.indexOf("\n", keepFrom)
        val start = if (boundary >= 0 && boundary + 1 < builder.length) boundary + 1 else keepFrom
        if (start <= 0) return

        builder.delete(0, start)
        trimmed = true
    }
}

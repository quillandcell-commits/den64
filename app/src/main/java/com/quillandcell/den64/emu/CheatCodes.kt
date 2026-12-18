package com.quillandcell.den64.emu

/**
 * GameShark / Action Replay codes as players paste them: one "XXXXXXXX YYYY" per line
 * (8 hex digits of address, 4 of value). Spaces, dashes or colons between the two halves
 * are fine, as are blank lines and "#" comments. Everything is checked here before it goes
 * anywhere near the core.
 */
object CheatCodes {
    const val MAX_LINES = 128

    private val LINE = Regex("""^([0-9A-Fa-f]{8})[\s:\-]*([0-9A-Fa-f]{4})$""")

    sealed interface Result {
        /** Cleaned-up code, one "XXXXXXXX YYYY" per line, upper case. */
        data class Ok(val code: String, val lines: Int) : Result
        data class Error(val message: String) : Result
    }

    fun parse(text: String): Result {
        val lines = text.lines().map { it.substringBefore('#').trim() }.filter { it.isNotEmpty() }
        if (lines.isEmpty()) return Result.Error("Enter at least one code line, like 8033B177 0020.")
        if (lines.size > MAX_LINES) return Result.Error("That's more than $MAX_LINES lines. Split it into several cheats.")
        val out = ArrayList<String>(lines.size)
        lines.forEachIndexed { i, line ->
            val m = LINE.matchEntire(line)
                ?: return Result.Error("Line ${i + 1} (“${line.take(24)}”) isn't a code. Each line needs 8 + 4 hex digits, like 8033B177 0020.")
            out += "${m.groupValues[1].uppercase()} ${m.groupValues[2].uppercase()}"
        }
        return Result.Ok(out.joinToString("\n"), out.size)
    }
}

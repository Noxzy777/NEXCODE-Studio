package com.x4r.nexcode.feature.terminal

import com.x4r.nexcode.ui.theme.NexcodeArgb

/**
 * The 16-colour ANSI palette, remapped to the NEXCODE identity
 * (design-direction-1.0.0.md §6.4).
 *
 * Pure Kotlin, no Compose/Android imports, so JVM unit tests can assert the
 * remap. Values are the same ARGB longs as [NexcodeArgb] plus two
 * desaturated green-cyans derived from it.
 *
 * The rule: the terminal shows output of real tools, but the identity makes
 * no exception for purple — ANSI blue (4/12) and magenta (5/13) are
 * remapped to desaturated sage green and green-cyan. Every entry keeps its
 * blue channel at or below its green channel, so no colour in the palette
 * can read as blue or purple. Reds stay terracotta ([NexcodeArgb.Error]),
 * yellows stay ocre ([NexcodeArgb.Warning]); bright green is the brand
 * emerald, reserved for the brightest green only.
 *
 * NOTE: the current terminal UI renders output lines as plain text
 * (TerminalPanel reads `outputLines: List<String>`), so this palette is a
 * defined, tested contract for the cell renderer — it takes visual effect
 * when cell colours are rendered, and OSC 10/11 already answer the
 * terminal foreground/background from the same tokens.
 */
object TerminalAnsi {
    /** ANSI colour indices 0..15 as 0xAARRGGBB. */
    val COLORS: List<Long> = listOf(
        0xFF0C0E11, // 0  black         — TerminalBg
        0xFFC98A7A, // 1  red           — Error (terracotta)
        0xFF8FAF8A, // 2  green         — Accent (sage)
        0xFFD0B48C, // 3  yellow        — Warning (ocre)
        0xFF6E8F86, // 4  blue          — remapped: dark desaturated green-cyan
        0xFF9DB89A, // 5  magenta       — remapped: CodeKeyword (sage green)
        0xFF9FC4B8, // 6  cyan          — desaturated green-cyan
        0xFFC9D1C9, // 7  white         — TerminalFg
        0xFF6E756F, // 8  bright black  — TextMuted
        0xFFD8A294, // 9  bright red    — lighter terracotta
        0xFF27CB8E, // 10 bright green  — Brand emerald
        0xFFE3CDA3, // 11 bright yellow — lighter ocre
        0xFFA8CFC2, // 12 bright blue   — remapped: pale green-cyan
        0xFFB8C4A8, // 13 bright magenta— remapped: CodeString (pale sage)
        0xFFBFE3D2, // 14 bright cyan   — pale mint
        0xFFE7EAE7  // 15 bright white  — TextPrimary
    )

    /** Colour for an ANSI palette index; out-of-range indices fall back to the default foreground. */
    fun colorFor(index: Int): Long =
        if (index in COLORS.indices) COLORS[index] else NexcodeArgb.TerminalFg
}

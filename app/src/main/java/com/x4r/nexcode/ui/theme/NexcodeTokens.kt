package com.x4r.nexcode.ui.theme

/**
 * Design tokens — NEXCODE Studio 1.0.0 (docs/design-direction-1.0.0.md §6).
 *
 * Pure Kotlin, no Compose/Android imports, so JVM unit tests can assert on
 * the exact values and on WCAG contrast without a device.
 *
 * Single source of truth for every colour in the app: [NexcodePalette] maps
 * these ARGB values to Compose [androidx.compose.ui.graphics.Color]; no other
 * file may hard-code a colour literal (see the colour sweep in the design
 * doc §8 fase 7).
 *
 * Brand greens are sampled from the official icon (design-refs/06):
 * bright #3EF99E, medium #27CB8E, deep #019065, background #000000.
 * There is no purple, violet, lilac or saturated blue anywhere in this
 * file — the purple of the v1.0.0 promo (design-refs/01) was a generation
 * accident, not the brand.
 */
object NexcodeArgb {
    // 6.1 Fundos e superfícies (base 0.9.9, preservada).
    const val Background: Long = 0xFF0F1115
    const val CodeBackground: Long = 0xFF111419
    const val Surface: Long = 0xFF14171C
    const val SurfaceRaised: Long = 0xFF191D23
    const val SurfaceMuted: Long = 0xFF0C0E11
    const val Divider: Long = 0xFF292E35
    const val BorderStrong: Long = 0xFF343B44

    // 6.2 Verde oficial — dois registros. Esmeralda = marca (um elemento por
    // tela, além do logo); sálvia = acento de interface.
    const val BrandBright: Long = 0xFF3EF99E
    const val Brand: Long = 0xFF27CB8E
    const val BrandDeep: Long = 0xFF019065
    const val Accent: Long = 0xFF8FAF8A
    const val AccentMuted: Long = 0xFF1D2A20
    const val AccentMutedBrand: Long = 0xFF0B2E21

    // 6.3 Texto.
    const val TextPrimary: Long = 0xFFE7EAE7
    const val TextSecondary: Long = 0xFF929A94
    /** Metadados não-essenciais e placeholders only (~3.9:1 — never action text). */
    const val TextMuted: Long = 0xFF6E756F
    const val TextOnBrand: Long = 0xFF0F1115

    // 6.4 Estados semânticos e código/terminal.
    const val Success: Long = 0xFF8FAF8A
    const val SuccessBrand: Long = 0xFF27CB8E
    const val Warning: Long = 0xFFD0B48C
    const val Error: Long = 0xFFC98A7A
    const val Info: Long = 0xFF8FAF8A
    const val CodeKeyword: Long = 0xFF9DB89A
    const val CodeString: Long = 0xFFB8C4A8
    const val CodeComment: Long = 0xFF7E8C7E
    const val CodeNumber: Long = 0xFFD0B48C
    const val CodeAnnotation: Long = 0xFF9DB89A
    const val TerminalFg: Long = 0xFFC9D1C9
    const val TerminalBg: Long = 0xFF0C0E11
    const val TerminalCursor: Long = 0xFF27CB8E
}

/**
 * WCAG 2.x relative luminance / contrast ratio over ARGB Longs.
 * Used by the design-system tests to re-measure the pairs the design doc
 * §4.2/§6 quotes (target: >= 4.5:1 for normal text, >= 3:1 for large
 * text/icons).
 */
object NexcodeContrast {
    /** Contrast ratio between two ARGB colours, 1.0 (same) .. 21.0. */
    fun ratio(foregroundArgb: Long, backgroundArgb: Long): Double {
        val l1 = luminance(foregroundArgb)
        val l2 = luminance(backgroundArgb)
        val (light, dark) = if (l1 >= l2) l1 to l2 else l2 to l1
        return (light + 0.05) / (dark + 0.05)
    }

    /** Relative luminance of an sRGB colour (0.0 .. 1.0). */
    fun luminance(argb: Long): Double {
        fun channel(shift: Int): Double {
            val c = ((argb shr shift) and 0xFF) / 255.0
            return if (c <= 0.03928) c / 12.92 else Math.pow((c + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * channel(16) + 0.7152 * channel(8) + 0.0722 * channel(0)
    }

    /**
     * True when a colour reads as saturated blue, violet or purple: hue in
     * the 200°–300° band with a channel spread above 24/255. Near-black
     * blue-tinted neutrals (Background #0F1115, spread 6) are not flagged —
     * the rule targets the saturated "AI purple/blue" the brand forbids,
     * not a barely perceptible tint in a dark neutral.
     */
    fun isSaturatedBlueOrPurple(argb: Long): Boolean {
        val r = ((argb shr 16) and 0xFF).toDouble()
        val g = ((argb shr 8) and 0xFF).toDouble()
        val b = (argb and 0xFF).toDouble()
        val max = maxOf(r, g, b)
        val min = minOf(r, g, b)
        val delta = max - min
        if (delta <= 24.0) return false
        val hue = when (max) {
            r -> 60.0 * (((g - b) / delta) % 6.0)
            g -> 60.0 * ((b - r) / delta + 2.0)
            else -> 60.0 * ((r - g) / delta + 4.0)
        }
        val h = (hue + 360.0) % 360.0
        return h in 200.0..300.0
    }
}

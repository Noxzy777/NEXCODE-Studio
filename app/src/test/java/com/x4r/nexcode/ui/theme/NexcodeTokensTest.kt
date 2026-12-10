package com.x4r.nexcode.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Design-system tests — tokens (design-direction-1.0.0.md §6).
 *
 * Guards the brand: the emerald greens sampled from the official icon
 * (design-refs/06), the measured WCAG contrast pairs, and the ban on
 * saturated blue/purple (the v1.0.0 promo accident). The token sweep reads
 * every Long constant of [NexcodeArgb] by reflection, so a new token is
 * covered automatically.
 */
class NexcodeTokensTest {

    @Test fun `brand greens are the icon sampling, not estimates`() {
        assertEquals(0xFF3EF99E, NexcodeArgb.BrandBright)
        assertEquals(0xFF27CB8E, NexcodeArgb.Brand)
        assertEquals(0xFF019065, NexcodeArgb.BrandDeep)
    }

    @Test fun `no token is saturated blue or purple`() {
        NexcodeArgb::class.java.declaredFields
            .filter { it.type == Long::class.javaPrimitiveType }
            .forEach { field ->
                field.isAccessible = true
                val value = field.getLong(null)
                assertFalse(
                    "Token ${field.name} is saturated blue/purple: ${value.toString(16)}",
                    NexcodeContrast.isSaturatedBlueOrPurple(value)
                )
            }
    }

    @Test fun `the old Palenight defaults are flagged by the guard`() {
        assertTrue(NexcodeContrast.isSaturatedBlueOrPurple(0xFFC792EA)) // purple keyword
        assertTrue(NexcodeContrast.isSaturatedBlueOrPurple(0xFF82AAFF)) // blue annotation
        assertTrue(NexcodeContrast.isSaturatedBlueOrPurple(0xFF697098)) // blue-grey comment
    }

    @Test fun `all tokens are fully opaque`() {
        NexcodeArgb::class.java.declaredFields
            .filter { it.type == Long::class.javaPrimitiveType }
            .forEach { field ->
                field.isAccessible = true
                val value = field.getLong(null)
                assertEquals("Token ${field.name} is not opaque", 0xFFL, value ushr 24)
            }
    }

    @Test fun `text pairs pass WCAG AA on the app background`() {
        assertContrastAtLeast(4.5, NexcodeArgb.TextPrimary, NexcodeArgb.Background)
        assertContrastAtLeast(4.5, NexcodeArgb.TextSecondary, NexcodeArgb.Background)
        assertContrastAtLeast(4.5, NexcodeArgb.Accent, NexcodeArgb.Background)
        assertContrastAtLeast(4.5, NexcodeArgb.CodeComment, NexcodeArgb.Background)
        assertContrastAtLeast(4.5, NexcodeArgb.CodeKeyword, NexcodeArgb.Background)
        assertContrastAtLeast(4.5, NexcodeArgb.CodeString, NexcodeArgb.Background)
        assertContrastAtLeast(4.5, NexcodeArgb.Error, NexcodeArgb.Background)
        assertContrastAtLeast(4.5, NexcodeArgb.Warning, NexcodeArgb.Background)
        assertContrastAtLeast(4.5, NexcodeArgb.TerminalFg, NexcodeArgb.TerminalBg)
    }

    @Test fun `text on the brand button passes WCAG AA`() {
        assertContrastAtLeast(4.5, NexcodeArgb.TextOnBrand, NexcodeArgb.Brand)
    }

    @Test fun `selected and surface pairs pass WCAG AA`() {
        assertContrastAtLeast(4.5, NexcodeArgb.TextSecondary, NexcodeArgb.Surface)
        assertContrastAtLeast(4.5, NexcodeArgb.Accent, NexcodeArgb.AccentMuted)
        assertContrastAtLeast(4.5, NexcodeArgb.BrandDeep, NexcodeArgb.Background)
    }

    @Test fun `TextMuted stays below AA on purpose - decorative metadata only`() {
        // If this ever passes AA, the restriction in NexcodeArgb.TextMuted
        // ("never action text") no longer matches the value.
        val ratio = NexcodeContrast.ratio(NexcodeArgb.TextMuted, NexcodeArgb.Background)
        assertTrue("TextMuted/Background should stay below 4.5:1, got $ratio", ratio < 4.5)
        assertTrue("TextMuted/Background should stay readable as metadata, got $ratio", ratio >= 3.0)
    }

    @Test fun `palette maps the token values to Compose Color`() {
        assertEquals(NexcodeArgb.Brand.toInt(), NexcodePalette.Brand.toArgb())
        assertEquals(NexcodeArgb.BrandBright.toInt(), NexcodePalette.BrandBright.toArgb())
        assertEquals(NexcodeArgb.BrandDeep.toInt(), NexcodePalette.BrandDeep.toArgb())
        assertEquals(NexcodeArgb.Background.toInt(), NexcodePalette.Background.toArgb())
        assertEquals(NexcodeArgb.TerminalFg.toInt(), NexcodePalette.TerminalFg.toArgb())
        assertEquals(NexcodeArgb.TerminalBg.toInt(), NexcodePalette.TerminalBg.toArgb())
        assertEquals(NexcodeArgb.TerminalCursor.toInt(), NexcodePalette.TerminalCursor.toArgb())
        assertEquals(NexcodeArgb.SurfaceMuted.toInt(), NexcodePalette.SurfaceMuted.toArgb())
        assertEquals(NexcodeArgb.TextMuted.toInt(), NexcodePalette.TextMuted.toArgb())
    }

    @Test fun `shape rule is 0dp panels, 2dp controls, 8dp chat bubbles`() {
        assertEquals(RoundedCornerShape(0.dp), NexcodeShapes.Panel)
        assertEquals(RoundedCornerShape(2.dp), NexcodeShapes.Control)
        assertEquals(RoundedCornerShape(8.dp), NexcodeShapes.ChatBubble)
    }

    @Test fun `spacing scale is 4 8 12 16 24`() {
        assertEquals(4.dp, NexcodeSpacing.XSmall)
        assertEquals(8.dp, NexcodeSpacing.Small)
        assertEquals(12.dp, NexcodeSpacing.Medium)
        assertEquals(16.dp, NexcodeSpacing.Large)
        assertEquals(24.dp, NexcodeSpacing.XLarge)
    }

    private fun assertContrastAtLeast(minimum: Double, foreground: Long, background: Long) {
        val ratio = NexcodeContrast.ratio(foreground, background)
        assertTrue(
            "Contrast ${foreground.toString(16)} on ${background.toString(16)} is $ratio, expected >= $minimum",
            ratio >= minimum
        )
    }
}

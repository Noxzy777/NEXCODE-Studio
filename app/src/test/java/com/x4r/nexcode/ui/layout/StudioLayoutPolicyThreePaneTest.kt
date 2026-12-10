package com.x4r.nexcode.ui.layout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Design-system tests — three-pane PC layout (design-direction-1.0.0.md
 * §5.1/§7.2, mission decision 2: adaptive Agent width, not fixed).
 *
 * The Agent panel is 280dp up to 1100dp and 320dp above; the explorer stays
 * 280dp; at the 840dp three-pane threshold the code area still keeps at
 * least 280dp. The three-pane threshold matches the persistent-explorer
 * threshold, so the three panels appear together.
 */
class StudioLayoutPolicyThreePaneTest {

    @Test fun `three-pane layout starts at 840dp`() {
        assertFalse(StudioLayoutPolicy.useThreePaneLayout(839))
        assertTrue(StudioLayoutPolicy.useThreePaneLayout(840))
        assertTrue(StudioLayoutPolicy.useThreePaneLayout(1024))
        assertTrue(StudioLayoutPolicy.useThreePaneLayout(1920))
    }

    @Test fun `three-pane threshold matches the persistent explorer threshold`() {
        assertEquals(
            StudioLayoutPolicy.PERSISTENT_EXPLORER_MIN_WIDTH_DP,
            StudioLayoutPolicy.THREE_PANE_MIN_WIDTH_DP
        )
    }

    @Test fun `agent panel width is adaptive by breakpoint`() {
        assertEquals(280, StudioLayoutPolicy.agentPanelWidthDp(840))
        assertEquals(280, StudioLayoutPolicy.agentPanelWidthDp(1024))
        assertEquals(280, StudioLayoutPolicy.agentPanelWidthDp(1099))
        assertEquals(320, StudioLayoutPolicy.agentPanelWidthDp(1100))
        assertEquals(320, StudioLayoutPolicy.agentPanelWidthDp(1440))
    }

    @Test fun `code area keeps at least 280dp at the three-pane threshold`() {
        val width = 840
        val codeWidth = width - 280 - StudioLayoutPolicy.agentPanelWidthDp(width)
        assertTrue("code area is ${codeWidth}dp at 840dp", codeWidth >= 280)
    }

    @Test fun `agent panel never exceeds 320dp`() {
        listOf(840, 1100, 1440, 2560).forEach { width ->
            val agent = StudioLayoutPolicy.agentPanelWidthDp(width)
            assertTrue("agent width $agent at $width", agent in 280..320)
        }
    }
}

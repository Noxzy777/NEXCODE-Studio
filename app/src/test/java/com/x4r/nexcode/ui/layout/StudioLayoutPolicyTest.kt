package com.x4r.nexcode.ui.layout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StudioLayoutPolicyTest {
    @Test fun `persistent explorer starts at 840dp`() {
        assertFalse(StudioLayoutPolicy.usePersistentExplorer(839))
        assertTrue(StudioLayoutPolicy.usePersistentExplorer(840))
        assertTrue(StudioLayoutPolicy.usePersistentExplorer(1024))
    }

    @Test fun `compact top bar starts below 400dp`() {
        assertTrue(StudioLayoutPolicy.useCompactTopBar(320))
        assertTrue(StudioLayoutPolicy.useCompactTopBar(399))
        assertFalse(StudioLayoutPolicy.useCompactTopBar(400))
    }

    @Test fun `bottom panel adapts to constrained height`() {
        assertEquals(96, StudioLayoutPolicy.bottomPanelContentHeightDp(360))
        assertEquals(144, StudioLayoutPolicy.bottomPanelContentHeightDp(480))
        assertEquals(184, StudioLayoutPolicy.bottomPanelContentHeightDp(620))
        assertEquals(220, StudioLayoutPolicy.bottomPanelContentHeightDp(800))
    }

    @Test fun `bottom panel height handles invalid and extreme constraints`() {
        assertEquals(0, StudioLayoutPolicy.bottomPanelContentHeightDp(0))
        assertEquals(0, StudioLayoutPolicy.bottomPanelContentHeightDp(-100))
        assertEquals(220, StudioLayoutPolicy.bottomPanelContentHeightDp(4000))
        assertEquals(48, StudioLayoutPolicy.bottomPanelContentHeightDp(240))
        assertEquals(48, StudioLayoutPolicy.bottomPanelContentHeightDp(320))
    }
}

package com.x4r.nexcode.ui.layout

/** Pure responsive decisions shared by the IDE's Compose surfaces. */
object StudioLayoutPolicy {
    /** The Explorer becomes persistent only when the full workspace can remain useful beside it. */
    fun usePersistentExplorer(widthDp: Int): Boolean = widthDp >= PERSISTENT_EXPLORER_MIN_WIDTH_DP

    /**
     * Three-pane PC layout (design-direction-1.0.0.md §5.1/§7.2): at
     * >=840dp the shell shows Workspace | Codex | Agent side by side,
     * in that order, instead of drawer + CÓDIGO/CHAT/PREVIEW modes.
     * Below it the narrow behaviour (drawer + modes) applies unchanged.
     */
    fun useThreePaneLayout(widthDp: Int): Boolean = widthDp >= THREE_PANE_MIN_WIDTH_DP

    /**
     * Agent panel width in the three-pane layout — adaptive by breakpoint
     * (open item 2, decided by the mission: not a fixed width). 280dp up to
     * 1100dp, 320dp above; the panel never takes width from the code area
     * below the explorer minimum.
     */
    fun agentPanelWidthDp(widthDp: Int): Int = when {
        widthDp >= AGENT_PANEL_WIDE_MIN_WIDTH_DP -> 320
        else -> 280
    }

    /** Below this width, secondary top-bar actions move into the overflow menu. */
    fun useCompactTopBar(widthDp: Int): Boolean = widthDp < COMPACT_TOP_BAR_MAX_WIDTH_DP

    /**
     * Expanded bottom-panel body height based on the actual workspace content height.
     * Values stay bounded so a keyboard-resized or short window retains editor space.
     */
    fun bottomPanelContentHeightDp(availableHeightDp: Int): Int {
        val safeHeight = availableHeightDp.coerceAtLeast(0)
        val preferredBodyHeight = when {
            safeHeight <= 420 -> 128
            safeHeight <= 540 -> 152
            safeHeight <= 700 -> 184
            else -> 220
        }
        // Reserve at most 40% of the workspace height for the whole panel.
        // The tab strip itself is 48dp, so subtract it before sizing the body.
        val maxPanelHeight = (safeHeight * MAX_BOTTOM_PANEL_HEIGHT_FRACTION).toInt()
        val maxBodyHeight = (maxPanelHeight - BOTTOM_PANEL_TABS_HEIGHT_DP).coerceAtLeast(0)
        return when {
            maxBodyHeight == 0 -> 0
            maxBodyHeight < MIN_USABLE_BODY_HEIGHT_DP -> minOf(maxBodyHeight, COMPACT_HINT_HEIGHT_DP)
            else -> minOf(preferredBodyHeight, maxBodyHeight)
        }
    }

    private const val MAX_BOTTOM_PANEL_HEIGHT_FRACTION = 0.40
    private const val BOTTOM_PANEL_TABS_HEIGHT_DP = 48
    private const val MIN_USABLE_BODY_HEIGHT_DP = 96
    private const val COMPACT_HINT_HEIGHT_DP = 48

    const val PERSISTENT_EXPLORER_MIN_WIDTH_DP = 840
    const val THREE_PANE_MIN_WIDTH_DP = 840
    const val AGENT_PANEL_WIDE_MIN_WIDTH_DP = 1100
    const val COMPACT_TOP_BAR_MAX_WIDTH_DP = 400
}

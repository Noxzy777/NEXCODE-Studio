package com.x4r.nexcode.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * NEXCODE palette + typography (REDESIGN.md §4.1/§4.2; design-direction-1.0.0.md §6).
 *
 * One interface accent (#8FAF8A, sage) plus one brand green sampled from the
 * official icon (#27CB8E emerald, #3EF99E bright, #019065 deep). Emerald is
 * the brand accent: it appears on at most one element per screen besides
 * the logo (the Build button / the screen's primary action). Everything
 * else uses the sage Accent. No purple, violet or saturated blue anywhere.
 *
 * Values live in [NexcodeArgb] (pure Kotlin, unit-tested); this object only
 * maps them to Compose [Color]. Minimum UI text is 10sp. Pairing: system
 * sans for UI, system monospace for code (no bundled font files are shipped
 * yet — see ROADMAP; the pairing is explicit in the Typography object
 * rather than inherited from Material).
 */
object NexcodePalette {
    val Background = Color(NexcodeArgb.Background)
    val Surface = Color(NexcodeArgb.Surface)
    val SurfaceRaised = Color(NexcodeArgb.SurfaceRaised)
    val SurfaceMuted = Color(NexcodeArgb.SurfaceMuted)
    val Divider = Color(NexcodeArgb.Divider)
    val BorderStrong = Color(NexcodeArgb.BorderStrong)
    val TextPrimary = Color(NexcodeArgb.TextPrimary)
    val TextSecondary = Color(NexcodeArgb.TextSecondary)
    val TextMuted = Color(NexcodeArgb.TextMuted)
    val TextOnBrand = Color(NexcodeArgb.TextOnBrand)
    val Accent = Color(NexcodeArgb.Accent)
    val AccentMuted = Color(NexcodeArgb.AccentMuted)
    val AccentMutedBrand = Color(NexcodeArgb.AccentMutedBrand)
    val Brand = Color(NexcodeArgb.Brand)
    val BrandBright = Color(NexcodeArgb.BrandBright)
    val BrandDeep = Color(NexcodeArgb.BrandDeep)
    val CodeBackground = Color(NexcodeArgb.CodeBackground)
    val Error = Color(NexcodeArgb.Error)
    val Warning = Color(NexcodeArgb.Warning)
    val Success = Color(NexcodeArgb.Success)
    val SuccessBrand = Color(NexcodeArgb.SuccessBrand)
    val Info = Color(NexcodeArgb.Info)
    val CodeString = Color(NexcodeArgb.CodeString)
    val CodeComment = Color(NexcodeArgb.CodeComment)
    val CodeNumber = Color(NexcodeArgb.CodeNumber)
    val CodeKeyword = Color(NexcodeArgb.CodeKeyword)
    val CodeAnnotation = Color(NexcodeArgb.CodeAnnotation)
    val TerminalFg = Color(NexcodeArgb.TerminalFg)
    val TerminalBg = Color(NexcodeArgb.TerminalBg)
    val TerminalCursor = Color(NexcodeArgb.TerminalCursor)
}

/**
 * Shape rule (design-direction §6.5 — resolves the one shape inconsistency
 * in the app): 0dp panels/drawer/dialogs/tabs/fields, 2dp buttons/controls,
 * 8dp only for chat message bubbles (conversation, not panel).
 */
object NexcodeShapes {
    val Panel = RoundedCornerShape(0.dp)
    val Control = RoundedCornerShape(2.dp)
    val ChatBubble = RoundedCornerShape(8.dp)
}

/** Spacing scale (design-direction §6.5): 4dp base; 8/12/16/24dp steps. */
object NexcodeSpacing {
    val XSmall: Dp = 4.dp
    val Small: Dp = 8.dp
    val Medium: Dp = 12.dp
    val Large: Dp = 16.dp
    val XLarge: Dp = 24.dp
}

/** Sans for UI, monospace for code — the pairing is declared here, not inherited. */
object NexcodeFonts {
    val Sans: FontFamily = FontFamily.SansSerif
    val Mono: FontFamily = FontFamily.Monospace
}

private val NexcodeTypography = Typography(
    // Screen title (welcome / AI Control Center only, design-direction §6.5):
    // 20sp medium / 28sp. Never on a work screen.
    titleLarge = TextStyle(
        fontFamily = NexcodeFonts.Sans, fontWeight = FontWeight.Medium,
        fontSize = 20.sp, lineHeight = 28.sp
    ),
    // Section titles: 11sp, semibold, uppercase + tracking applied at the call site.
    titleSmall = TextStyle(
        fontFamily = NexcodeFonts.Sans, fontWeight = FontWeight.SemiBold,
        fontSize = 11.sp, lineHeight = 15.sp, letterSpacing = 1.1.sp
    ),
    // Body: 12sp regular.
    bodyMedium = TextStyle(
        fontFamily = NexcodeFonts.Sans, fontWeight = FontWeight.Normal,
        fontSize = 12.sp, lineHeight = 18.sp
    ),
    // Secondary text: 11sp, never below 10sp anywhere in the UI.
    bodySmall = TextStyle(
        fontFamily = NexcodeFonts.Sans, fontWeight = FontWeight.Normal,
        fontSize = 11.sp, lineHeight = 16.sp
    ),
    // Action labels: 11sp semibold uppercase.
    labelLarge = TextStyle(
        fontFamily = NexcodeFonts.Sans, fontWeight = FontWeight.SemiBold,
        fontSize = 11.sp, lineHeight = 15.sp, letterSpacing = 0.8.sp
    ),
    // Code: 13sp / 20sp monospace.
    bodyLarge = TextStyle(
        fontFamily = NexcodeFonts.Mono, fontWeight = FontWeight.Normal,
        fontSize = 13.sp, lineHeight = 20.sp
    )
)

private val NexcodeDarkColors = darkColorScheme(
    primary = NexcodePalette.Accent,
    onPrimary = NexcodePalette.Background,
    secondary = NexcodePalette.Accent,
    background = NexcodePalette.Background,
    onBackground = NexcodePalette.TextPrimary,
    surface = NexcodePalette.Surface,
    onSurface = NexcodePalette.TextPrimary,
    surfaceVariant = NexcodePalette.SurfaceRaised,
    onSurfaceVariant = NexcodePalette.TextSecondary,
    outline = NexcodePalette.Divider,
    error = NexcodePalette.Error,
    onError = NexcodePalette.Background
)

@Composable
fun NexcodeTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = NexcodeDarkColors,
        typography = NexcodeTypography,
        content = content
    )
}

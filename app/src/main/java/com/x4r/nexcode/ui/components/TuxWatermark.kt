package com.x4r.nexcode.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import com.x4r.nexcode.R

/**
 * Tux watermark (design-direction-1.0.0.md §6.6, sketch 02).
 *
 * The Tux from design-refs/03 (cropped, near-black made transparent) as a
 * background mark behind the editor and the welcome screen only — never
 * behind settings, search, APK or dialog text. Opacity 6% (inside the
 * 4–8% band): recognisable on a still glance, never competing with a line
 * of code. No animation, no glow, no parallax; if a device check ever
 * shows a legibility loss, the opacity goes down — legibility wins.
 *
 * `contentDescription = null`: decorative, ignored by accessibility.
 */
@Composable
fun TuxWatermark(
    modifier: Modifier = Modifier,
    alpha: Float = TUX_WATERMARK_ALPHA
) {
    Image(
        painter = painterResource(id = R.drawable.tux_watermark),
        contentDescription = null,
        contentScale = ContentScale.Fit,
        alpha = alpha,
        modifier = modifier.fillMaxSize()
    )
}

const val TUX_WATERMARK_ALPHA = 0.06f

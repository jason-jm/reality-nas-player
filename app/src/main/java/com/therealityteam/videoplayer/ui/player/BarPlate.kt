package com.therealityteam.videoplayer.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.PicoTheme

/** A single opaque surface keeps the player's bar and menus the same colour against any scene. */
internal val playbackSurfaceColor: Color
    @Composable get() = if (PicoTheme.colorScheme.labelPrimary.luminance() < 0.5f) Color(0xFFC6C9C7) else Color(0xFF343837)

internal val controlRowPadding = 3.dp
internal val platePadding = 6.dp
private val visibleRailInset = 26.dp

/** Space above the visible plate for the seek badge and the upper half of the grab target. */
internal val playbackPreviewOverhang
    @Composable get() = (platePadding + controlRowPadding + timelineRailCenter - visibleRailInset).coerceAtLeast(0.dp)

@Composable
fun BarPlate(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(modifier) {
        Box(Modifier.matchParentSize().holdPictureDismissal().padding(top = playbackPreviewOverhang)
            .background(playbackSurfaceColor, RoundedCornerShape(26.dp)))
        Box(Modifier.padding(platePadding)) { content() }
    }
}

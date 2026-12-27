package com.therealityteam.videoplayer.ui.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.SegmentControl
import com.pico.spatial.ui.design.SegmentItem
import com.pico.spatial.ui.design.Slider
import com.pico.spatial.ui.design.Text
import com.therealityteam.videoplayer.R
import com.therealityteam.videoplayer.ui.common.*
import com.therealityteam.videoplayer.ui.library.FeaturedHistory
import com.therealityteam.videoplayer.ui.library.FeaturedPreset
import com.therealityteam.videoplayer.ui.library.FeaturedSettings
import com.therealityteam.videoplayer.ui.theme.glassSurface
import com.therealityteam.videoplayer.ui.theme.secondaryButtonColors
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@get:StringRes
internal val FeaturedPreset?.label: Int
    get() = when (this) {
        FeaturedPreset.FOR_YOU -> R.string.featured_for_you
        FeaturedPreset.DISCOVER -> R.string.featured_discover
        FeaturedPreset.TOP_RATED -> R.string.featured_rated
        FeaturedPreset.ARTWORK -> R.string.featured_art
        null -> R.string.featured_custom
    }

@Composable
internal fun FeaturedSettingsPage(settings: FeaturedSettings, save: (FeaturedSettings) -> Unit) {
    val weights = settings.weights
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var cleared by remember { mutableStateOf(false) }
    DetailPane(title = stringResource(R.string.featured_settings), subtitle = stringResource(R.string.featured_scope)) {
        GroupLabel(stringResource(R.string.featured_strategy))
        SegmentControl(modifier = Modifier.fillMaxWidth()) {
            FeaturedPreset.entries.forEach { preset ->
                SegmentItem(
                    selected = weights.preset == preset,
                    onClick = { save(settings.copy(weights = preset.weights)) },
                    title = { Text(stringResource(preset.label)) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        val note = when (weights.preset) {
            FeaturedPreset.FOR_YOU -> R.string.featured_for_you_note
            FeaturedPreset.DISCOVER -> R.string.featured_discover_note
            FeaturedPreset.TOP_RATED -> R.string.featured_rated_note
            FeaturedPreset.ARTWORK -> R.string.featured_art_note
            null -> R.string.featured_custom_note
        }
        DetailNote(stringResource(note))
        GroupLabel(stringResource(R.string.featured_weights))
        Column(Modifier.fillMaxWidth().glassSurface()
            .padding(horizontal = 22.dp, vertical = 10.dp)) {
            Weight(R.string.featured_history, weights.history) { save(settings.copy(weights = weights.copy(history = it))) }
            Weight(R.string.featured_favourites, weights.favourites) { save(settings.copy(weights = weights.copy(favourites = it))) }
            Weight(R.string.featured_rating, weights.rating) { save(settings.copy(weights = weights.copy(rating = it))) }
            Weight(R.string.featured_freshness, weights.freshness) { save(settings.copy(weights = weights.copy(freshness = it))) }
            Weight(R.string.featured_repeats, weights.repetition) { save(settings.copy(weights = weights.copy(repetition = it))) }
        }
        DetailSwitchRow(
            title = stringResource(R.string.featured_hide_finished), checked = settings.hideFinished,
            onCheckedChange = { save(settings.copy(hideFinished = it)) },
        )
        DetailSwitchRow(
            title = stringResource(R.string.featured_start), checked = settings.startHere,
            onCheckedChange = { save(settings.copy(startHere = it)) },
        )
        DetailNote(stringResource(R.string.featured_private))
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Button(onClick = { save(FeaturedSettings()) }, colors = secondaryButtonColors()) {
                Text(stringResource(R.string.featured_reset))
            }
            Button(enabled = !cleared, colors = secondaryButtonColors(), onClick = {
                scope.launch { FeaturedHistory.clear(context); cleared = true }
            }) {
                Text(stringResource(if (cleared) R.string.featured_cleared else R.string.featured_clear))
            }
        }
    }
}

@Composable
private fun Weight(@StringRes label: Int, value: Int, commit: (Int) -> Unit) {
    val text = stringResource(label)
    // The PICO drag handler can retain its initial callbacks across preset changes.
    // Commit against the latest settings so a single drag cannot reset the other weights.
    val submit by rememberUpdatedState(commit)
    var pending by remember { mutableStateOf<Int?>(null) }
    val shown = pending ?: value
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(text, modifier = Modifier.width(196.dp), style = PicoTheme.typography.bodyMedium)
        Slider(
            value = shown.toFloat(), valueRange = 0f..100f,
            onValueChange = { pending = it.roundToInt().coerceIn(0, 100) },
            onValueChangeFinished = { pending?.let(submit); pending = null },
            modifier = Modifier.weight(1f).semantics { contentDescription = text },
        )
        Text(shown.toString(), color = PicoTheme.colorScheme.labelPrimary, style = PicoTheme.typography.titleSmall,
            modifier = Modifier.width(44.dp), textAlign = TextAlign.End)
    }
}

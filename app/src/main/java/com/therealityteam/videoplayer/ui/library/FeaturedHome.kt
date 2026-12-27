package com.therealityteam.videoplayer.ui.library

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.BiasAlignment
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import kotlinx.coroutines.delay
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.Icon
import com.pico.spatial.ui.design.IconButton
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.haptic.controllerHapticFeedback
import com.pico.spatial.ui.foundation.hover.spatialHoverEffect
import com.pico.spatial.ui.foundation.vibrant.Vibrant
import com.pico.spatial.ui.foundation.vibrant.withVibrant
import com.therealityteam.videoplayer.R
import com.therealityteam.videoplayer.data.model.MediaItem
import com.therealityteam.videoplayer.ui.common.EmptyState
import com.therealityteam.videoplayer.ui.common.readableSynopsis
import com.therealityteam.videoplayer.ui.theme.secondaryButtonColors
import com.therealityteam.videoplayer.ui.theme.ThemeBridge
import com.therealityteam.videoplayer.ui.theme.secondaryIconButtonColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch

internal class FeaturedScene(
    val data: FeaturedLibrary?, val card: MediaGroup?, val list: LazyListState,
    val select: (MediaGroup) -> Unit,
)

@Composable
private fun rememberFeaturedScene(
    groups: List<MediaGroup>, ready: Boolean, showAdult: Boolean, nav: LibraryNavState,
    settings: FeaturedSettings,
): FeaturedScene {
    val day = remember { java.time.LocalDate.now().toEpochDay() }
    val context = LocalContext.current.applicationContext
    val picks by key(ready, showAdult, settings) {
        produceState<FeaturedLibrary?>(null, groups, day) {
            if (ready) value = withContext(Dispatchers.Default) {
                val recent = if (settings.weights.repetition > 0) FeaturedHistory.counts(context, day, groups) else emptyMap()
                FeaturedLibrary.of(groups, day, showAdult, settings, recent)
            }
        }
    }
    val list = rememberLazyListState(nav.featuredIndex, nav.featuredOffset)
    DisposableEffect(list) {
        onDispose {
            nav.featuredIndex = list.firstVisibleItemIndex
            nav.featuredOffset = list.firstVisibleItemScrollOffset
        }
    }
    var selected by remember(settings) {
        mutableStateOf(nav.featuredKey.takeIf { nav.featuredSettings == settings })
    }
    SideEffect {
        nav.featuredSettings = settings
        nav.featuredKey = selected
    }
    val cards = picks?.spotlight.orEmpty()
    val view = LocalView.current
    val threshold = with(LocalDensity.current) { (spotlightHeight / 2).roundToPx() }
    val visible by remember(list, threshold) {
        derivedStateOf { list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset < threshold }
    }
    val keys = remember(cards) { cards.map { it.key } }
    LaunchedEffect(visible, keys, day, settings.weights.repetition) {
        if (visible && keys.isNotEmpty() && settings.weights.repetition > 0) {
            delay(1500)
            if (view.isShown && view.isAttachedToWindow) FeaturedHistory.record(context, day, keys)
        }
    }
    val current = cards.firstOrNull { it.key == selected } ?: cards.firstOrNull()
    return FeaturedScene(picks, current, list) { choice ->
        selected = choice.key
    }
}

private val spotlightHeight = 488.dp

/** One full-window picture behind both columns. Its lower edge follows the first shelf. */
@Composable
internal fun LibrarySurface(
    featured: Boolean, groups: List<MediaGroup>, ready: Boolean, showAdult: Boolean, nav: LibraryNavState,
    settings: FeaturedSettings,
    content: @Composable RowScope.(FeaturedScene?) -> Unit,
) {
    val scene = if (featured) rememberFeaturedScene(groups, ready, showAdult, nav, settings) else null
    val current = scene?.card
    Box(Modifier.fillMaxSize().clipToBounds()) {
        if (scene != null && current != null) {
            // The artwork extends across both panes. Fade its pixels out to the actual window
            // material, leaving the navigation, text and shelves on the system glass.
            Box(
                Modifier.fillMaxWidth().height(spotlightHeight)
                    .offset {
                        val list = scene.list
                        IntOffset(0, if (list.firstVisibleItemIndex == 0) -list.firstVisibleItemScrollOffset
                            else -spotlightHeight.roundToPx())
                    }
                    .artworkFade(),
            ) {
                Cover(current, true, current.backdropPath ?: current.representative.stillPath ?: current.posterPath)
            }
        }
        Row(Modifier.fillMaxSize()) { content(scene) }
    }
}

// Isolate the alpha masks to the picture. DstIn on the window itself would erase its other content.
private fun Modifier.artworkFade() = graphicsLayer {
    compositingStrategy = CompositingStrategy.Offscreen
}.drawWithCache {
    val horizontal = Brush.horizontalGradient(
        0f to Color.Transparent, .17f to Color.Black.copy(alpha = .05f),
        .45f to Color.Black.copy(alpha = .16f), .78f to Color.Black,
    )
    val vertical = Brush.verticalGradient(
        0f to Color.Black.copy(alpha = .72f), .32f to Color.Black,
        .62f to Color.Black.copy(alpha = .78f), 1f to Color.Transparent,
    )
    onDrawWithContent {
        drawContent()
        drawRect(horizontal, blendMode = BlendMode.DstIn)
        drawRect(vertical, blendMode = BlendMode.DstIn)
    }
}

@Composable
internal fun FeaturedHome(
    scene: FeaturedScene, ready: Boolean, resume: List<ContinueWatching.Entry>, onTune: () -> Unit,
    onPlay: (MediaGroup, MediaItem) -> Unit, onOpen: (MediaGroup) -> Unit,
    onSection: (LibSection) -> Unit, onSources: () -> Unit, modifier: Modifier,
) {
    val data = scene.data
    if (!ready || data == null || data.shelves.isEmpty()) {
        Box(modifier, contentAlignment = Alignment.Center) {
            if (!ready || data == null) EmptyState(title = stringResource(R.string.library_loading), loading = true)
            else EmptyState(
                title = stringResource(R.string.lib_empty_library_title), message = stringResource(R.string.lib_empty_shelf_hint),
                iconRes = R.drawable.ic_featured, action = {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(onClick = { onSection(LibSection.ALL) }, colors = secondaryButtonColors()) { Text(stringResource(R.string.lib_show_all)) }
                        Button(onClick = onSources) { Text(stringResource(R.string.nav_sources)) }
                    }
                },
            )
        }
        return
    }
    LazyColumn(modifier, state = scene.list, contentPadding = PaddingValues(bottom = 48.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp)) {
        item("spotlight") {
            if (data.spotlight.isEmpty()) {
                Row(Modifier.fillMaxWidth().padding(32.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text(stringResource(R.string.featured_no_unwatched), modifier = Modifier.weight(1f))
                    Button(onClick = onTune) { Text(stringResource(R.string.featured_tune)) }
                }
            } else Spotlight(data.spotlight, scene, onPlay, onOpen, onTune)
        }
        if (resume.isNotEmpty()) item("continue") {
            val entries = resume.take(12)
            FeaturedShelf(stringResource(R.string.cw_title), entries.size, 300.dp) { width ->
                items(entries, key = { it.group.key }) { entry ->
                    val group = entry.group
                    val interaction = remember { MutableInteractionSource() }
                    Box(Modifier.width(width).aspectRatio(2.14f).clip(RoundedCornerShape(18.dp))
                        .spatialHoverEffect()
                        .clickable(interactionSource = interaction, indication = LocalIndication.current) { onPlay(group, entry.item) }
                        .controllerHapticFeedback(interactionSource = interaction)) {
                        Cover(group, hero = false, path = entry.item.stillPath ?: group.backdropPath ?: group.posterPath)
                        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .88f).withVibrant(Vibrant.None)))))
                        Column(Modifier.align(Alignment.BottomStart).padding(16.dp, 14.dp)) {
                            Text(group.title, color = PicoTheme.colorScheme.labelPrimaryLight, style = PicoTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(ContinueWatching.subtitle(LocalContext.current, entry), color = PicoTheme.colorScheme.labelPrimaryLight.copy(alpha = .85f),
                                style = PicoTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (!entry.nextUp) CardProgress(entry.item.progress.fraction, Modifier.align(Alignment.BottomStart), onScrim = true)
                    }
                }
            }
        }
        items(data.shelves, key = { "rail-" + it.section.name }) { shelf ->
            val label = when (shelf.section) {
                LibSection.ALL -> R.string.sort_recent
                LibSection.FAVORITES -> R.string.nav_favorites
                else -> shelf.section.label
            }
            FeaturedShelf(stringResource(label), shelf.cards.size, 174.dp, { onSection(shelf.section) }) { width ->
                items(shelf.cards, key = { it.key }) { card ->
                    PosterCard(card, onClick = { onOpen(card) }, modifier = Modifier.width(width))
                }
            }
        }
    }
}

@Composable
private fun FeaturedShelf(
    title: String, count: Int, targetWidth: Dp, more: (() -> Unit)? = null, content: LazyListScope.(Dp) -> Unit,
) {
    val row = rememberLazyListState()
    val scope = rememberCoroutineScope()
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 32.dp)) {
        val gap = 18.dp
        val columns = ((maxWidth + gap) / (targetWidth + gap)).toInt().coerceAtLeast(1)
        val width = (maxWidth - gap * (columns - 1)) / columns
        fun step(direction: Int) {
            val start = (row.firstVisibleItemIndex + direction * columns).coerceIn(0, (count - columns).coerceAtLeast(0))
            scope.launch { row.animateScrollToItem(start) }
        }
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(title, style = PicoTheme.typography.titleLarge, color = PicoTheme.colorScheme.labelPrimary, modifier = Modifier.weight(1f))
                if (count > columns) {
                    IconButton(onClick = { step(-1) }, enabled = row.canScrollBackward, colors = secondaryIconButtonColors()) {
                        Icon(painterResource(R.drawable.ic_pc_back), stringResource(R.string.pc_previous), Modifier.size(18.dp))
                    }
                    IconButton(onClick = { step(1) }, enabled = row.canScrollForward, colors = secondaryIconButtonColors()) {
                        Icon(painterResource(R.drawable.ic_pc_forward), stringResource(R.string.pc_next), Modifier.size(18.dp))
                    }
                }
                if (more != null) Button(onClick = more, colors = secondaryButtonColors()) { Text(stringResource(R.string.lib_featured_more)) }
            }
            LazyRow(Modifier.fillMaxWidth(), state = row, horizontalArrangement = Arrangement.spacedBy(gap)) {
                content(width)
            }
        }
    }
}

/** A single background carries the current title, actions, and the film selector. */
@Composable
private fun Spotlight(
    cards: List<MediaGroup>, scene: FeaturedScene, play: (MediaGroup, MediaItem) -> Unit, open: (MediaGroup) -> Unit,
    onTune: () -> Unit,
) {
    val card = scene.card ?: return
    val colors = PicoTheme.colorScheme
    val first by key(card.key) {
        produceState<MediaItem?>(null, card) {
            value = withContext(Dispatchers.Default) { FeaturedLibrary.start(card) }
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth().height(spotlightHeight)) {
        val compact = maxWidth < 915.dp
        Box(Modifier.fillMaxSize().clickable(onClickLabel = stringResource(R.string.det_details)) { open(card) })
        val bottom = if (compact && cards.size > 1) 157.dp else 32.dp
        Column(Modifier.fillMaxHeight().fillMaxWidth(if (compact) 1f else .56f)
            .padding(start = 40.dp, end = 20.dp, top = 35.dp, bottom = bottom)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(painterResource(R.drawable.ic_featured), null, Modifier.size(22.dp), tint = colors.interaction)
                Text(stringResource(R.string.lib_featured_today), color = colors.labelPrimary, style = PicoTheme.typography.titleSmall)
                IconButton(onClick = onTune, colors = secondaryIconButtonColors()) {
                    Icon(painterResource(R.drawable.ic_settings), stringResource(R.string.featured_tune), Modifier.size(18.dp))
                }
            }
            Spacer(Modifier.weight(1f))
            Text(card.title, style = PicoTheme.typography.displaySmall.copy(fontSize = if (compact) 34.sp else 44.sp,
                lineHeight = if (compact) 40.sp else 52.sp, fontWeight = FontWeight.Bold),
                color = colors.labelPrimary, maxLines = if (compact) 1 else 2, overflow = TextOverflow.Ellipsis)
            val category = LibSection.entries.first { it.category == card.category }
            val meta = listOfNotNull(card.year?.toString(), stringResource(category.label),
                card.representative.genres.take(2).joinToString(" / ").ifBlank { null }).joinToString("   ·   ")
            Spacer(Modifier.height(9.dp))
            Text(meta, style = PicoTheme.typography.bodyMedium, color = colors.labelSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            readableSynopsis(card.representative.overview)?.let {
                Spacer(Modifier.height(12.dp))
                Text(it, color = colors.labelPrimary, style = PicoTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(24.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Button(enabled = first != null, onClick = { first?.let { play(card, it) } },
                    leadingIcon = { Icon(painterResource(R.drawable.ic_pc_play), null, Modifier.size(18.dp)) }) {
                    Text(stringResource(if (first?.progress?.let { it.started && !it.watched } == true)
                        R.string.det_resume else R.string.play))
                }
                Button(onClick = { open(card) }, colors = secondaryButtonColors()) { Text(stringResource(R.string.det_details)) }
            }
        }
        if (cards.size > 1) {
            val posterWidth = if (compact) 75.dp else ((maxWidth * .44f - 88.dp) / 5).coerceIn(60.dp, 104.dp)
            Row(
                Modifier.align(if (compact) Alignment.BottomStart else Alignment.BottomEnd)
                    .padding(start = 40.dp, end = 36.dp, bottom = if (compact) 24.dp else 32.dp)
                    .selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Bottom,
            ) {
                cards.forEach { option ->
                    key(option.key) {
                        val selected = option.key == card.key
                        val shape = RoundedCornerShape(13.dp)
                        val label = option.title
                        val image = option.posterPath ?: option.backdropPath
                        val interaction = remember { MutableInteractionSource() }
                        Box(Modifier.width(posterWidth).aspectRatio(2f / 3f)
                            .clip(shape).spatialHoverEffect()
                            .selectable(selected, role = Role.RadioButton, interactionSource = interaction,
                                indication = LocalIndication.current) { scene.select(option) }
                            .controllerHapticFeedback(interactionSource = interaction)
                            .semantics { contentDescription = label }
                            .border(if (selected) 3.dp else 1.dp,
                                if (selected) colors.interaction else colors.dividerLine, shape)) {
                            Cover(option, hero = false, path = image, thumb = true)
                            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                                0f to (if (selected) Color.Transparent else Color.Black.copy(alpha = .22f)),
                                .55f to Color.Black.copy(alpha = .12f), 1f to Color.Black.copy(alpha = .9f))))
                            Text(label, style = PicoTheme.typography.bodySmall, color = PicoTheme.colorScheme.labelPrimaryLight,
                                maxLines = 2, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.align(Alignment.BottomStart).padding(horizontal = 9.dp, vertical = 12.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Cover(group: MediaGroup, hero: Boolean, path: String?, thumb: Boolean = false) {
    val tint = ThemeBridge.ambient(group.dominantColor, group.title)
    Canvas(Modifier.fillMaxSize().clipToBounds().background(tint.withVibrant(Vibrant.Semidark))) {
        val center = Offset(size.width * .79f, size.height * .24f)
        repeat(6) { n -> drawCircle(Color.White.copy(alpha = .075f), radius = size.height * (.17f + n * .155f),
            center = center, style = Stroke(width = size.height * .06f)) }
    }
    if (path == null) return
    val width = when {
        thumb -> 224
        !hero -> 720
        path == group.posterPath -> 1024
        else -> 2048
    }
    key(path, width) {
        val cached = remember { cachedArtwork(path, width) }
        val picture by produceState(cached) { value = decodeArtwork(path, width) }
        picture?.let {
            Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
                alignment = if (hero && it.height > it.width) BiasAlignment(0f, -.52f) else Alignment.Center)
        }
    }
}

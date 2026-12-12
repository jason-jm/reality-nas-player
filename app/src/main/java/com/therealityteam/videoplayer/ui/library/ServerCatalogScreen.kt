package com.therealityteam.videoplayer.ui.library

import androidx.compose.foundation.Image
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.background
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import com.pico.spatial.ui.foundation.hover.spatialHoverEffect
import com.pico.spatial.ui.design.Icon
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.menu.Menu
import com.pico.spatial.ui.design.menu.MenuItem
import com.pico.spatial.ui.design.menu.rememberMenuPositionProvider
import com.pico.spatial.ui.design.windows.popup.HorizontalPlacement
import com.pico.spatial.ui.design.windows.popup.VerticalPlacement
import com.pico.spatial.ui.platform.LocalAudioEffectPlayer
import com.pico.spatial.ui.platform.SpatialSoundEffect
import com.therealityteam.videoplayer.R
import com.therealityteam.videoplayer.data.model.MediaItem
import com.therealityteam.videoplayer.data.model.MediaSourceConfig
import com.therealityteam.videoplayer.data.source.JellyfinCatalog
import com.therealityteam.videoplayer.data.source.JellyfinClient
import com.therealityteam.videoplayer.data.source.JellyfinClient.Item
import com.therealityteam.videoplayer.data.source.JellyfinClient.ItemType
import com.therealityteam.videoplayer.data.source.JellyfinPlayback
import com.therealityteam.videoplayer.data.source.ServerArtwork
import com.therealityteam.videoplayer.data.source.SourceFault
import com.therealityteam.videoplayer.data.source.faultOf
import com.therealityteam.videoplayer.ui.SystemBack
import com.therealityteam.videoplayer.ui.common.*
import com.therealityteam.videoplayer.ui.theme.secondaryButtonColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.koin.core.context.GlobalContext

internal data class ServerCatalogRoute(val sourceId: String, val query: String = "", val show: Item? = null, val library: Item? = null)

private class CatalogRows {
    val items = mutableStateListOf<Item>()
    val seen = mutableSetOf<String>()
    val scroll = LazyGridState()
    var offset by mutableIntStateOf(0)
    var loadedOffset: Int? = null
    var next by mutableStateOf<Int?>(null)
}

private class CatalogStep(val item: Item?, initialTerm: String = "") {
    var term by mutableStateOf(initialTerm)
        private set
    var rows by mutableStateOf(CatalogRows())
        private set
    fun search(value: String) {
        if (term.trim() != value.trim()) rows = CatalogRows()
        term = value
    }
}

@Composable
internal fun ServerCatalogScreen(route: ServerCatalogRoute, source: MediaSourceConfig, onBack: () -> Unit, onPlay: (MediaItem, List<MediaItem>) -> Unit) {
    val catalog = remember { GlobalContext.get().get<JellyfinCatalog>() }
    var session by remember { mutableStateOf<JellyfinClient.Session?>(null) }
    var loginFault by remember { mutableStateOf<SourceFault?>(null) }
    var loginAttempt by remember { mutableIntStateOf(0) }
    var term by remember { mutableStateOf(route.query) }
    var type by remember { mutableStateOf(ItemType.SERIES) }
    var show by remember { mutableStateOf(route.show) }
    var season by remember { mutableStateOf<Item?>(null) }
    val steps = remember { mutableStateListOf(CatalogStep(route.library ?: route.show, route.query)) }
    val step = steps.last()
    val direct = route.library != null || source.directEmby
    val ancestorShow = steps.lastOrNull { it.item?.type == ItemType.SERIES }?.item
    val goBack: () -> Unit = {
        when {
            direct && steps.size > 1 -> steps.removeAt(steps.lastIndex)
            direct -> onBack()
            season != null -> season = null
            show != null && route.show == null -> show = null
            else -> onBack()
        }
    }
    SystemBack(what = "server catalogue steps back", onBack = goBack)
    LaunchedEffect(loginAttempt) {
        loginFault = null
        try { session = catalog.open(source) }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { loginFault = faultOf(e) }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 32.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            PaneBackButton(stringResource(R.string.det_back), goBack)
            val names = if (direct) listOf(source.name) + steps.mapNotNull { it.item?.name }
                else listOfNotNull(source.name, show?.name, season?.name)
            Text(names.joinToString(" › "), style = PicoTheme.typography.titleLarge, maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
        if (direct) {
            LabelledField(stringResource(R.string.fix_search), step.term, step::search, placeholder = stringResource(R.string.search_hint))
        } else if (show == null) {
            LabelledField(stringResource(R.string.fix_search), term, { term = it }, placeholder = stringResource(R.string.search_hint))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(ItemType.SERIES to R.string.fix_kind_show, ItemType.MOVIE to R.string.nav_movies,
                    ItemType.EPISODE to R.string.catalog_episode_filter).forEach { (choice, label) ->
                    val active = type == choice
                    if (active) {
                        Button(onClick = {}, modifier = Modifier.semantics { selected = true }) { Text(stringResource(label)) }
                    } else {
                        Button(onClick = { type = choice }, colors = secondaryButtonColors()) { Text(stringResource(label)) }
                    }
                }
            }
        }
        val signedIn = session
        if (signedIn == null) {
            loginFault?.let {
                DetailNote(sourceFaultText(it, null))
                DetailActionRow(stringResource(R.string.vid_retry), onClick = { loginAttempt++ })
            } ?: DetailNote(stringResource(R.string.video_loading))
        } else key(signedIn, if (direct) step.rows else term.trim(), type, show?.id, season?.id) {
            ServerCatalogPage(catalog, source, signedIn, if (direct) step.term.trim() else term.trim(), type,
                if (direct) ancestorShow else show, season, if (direct) step.rows else remember { CatalogRows() },
                // 媒体库样式: a poster grid at every level, including the server's own 库/views at
                // the very top — Emby/Jellyfin returns a Primary image for those too (often an
                // auto-generated collage), same convention other open-source clients follow.
                direct = direct, parent = step.item, onFolder = { steps.add(CatalogStep(it)) },
                onShow = { show = it }, onSeason = { season = it }, onPlay = onPlay)
        }
    }
}

@Composable
private fun ServerCatalogPage(catalog: JellyfinCatalog, source: MediaSourceConfig, session: JellyfinClient.Session,
    term: String, type: ItemType, show: Item?, season: Item?, page: CatalogRows, direct: Boolean, parent: Item?,
    onFolder: (Item) -> Unit, onShow: (Item) -> Unit,
    onSeason: (Item) -> Unit, onPlay: (MediaItem, List<MediaItem>) -> Unit) {
    val rows = page.items
    val offset = page.offset
    var attempt by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var fault by remember { mutableStateOf<SourceFault?>(null) }
    var opening by remember { mutableStateOf(false) }
    var playFault by remember { mutableStateOf<SourceFault?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(offset, attempt) {
        if (page.loadedOffset == offset) { loading = false; return@LaunchedEffect }
        loading = true
        fault = null
        try {
            if ((direct || show == null) && term.isNotBlank() && offset == 0) delay(300)
            val result = if (direct) catalog.browseDirect(session, parent, show?.id, term, offset, page.seen)
                else catalog.browse(session, type, term, show?.id, season?.id, offset, page.seen)
            page.seen.addAll(result.items.map { it.id })
            rows.addAll(result.items)
            page.next = result.next
            page.loadedOffset = offset
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { fault = faultOf(e) }
        finally { loading = false }
    }
    LazyVerticalGrid(columns = GridCells.Adaptive(140.dp),
        modifier = Modifier.fillMaxSize(), state = page.scroll,
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (playFault != null) item(span = { GridItemSpan(maxLineSpan) }) { DetailNote(sourceFaultText(playFault!!, null)) }
        items(rows, key = { it.id }) { item ->
            val subtitle = when (item.type) {
                ItemType.EPISODE -> listOfNotNull(item.seriesName ?: show?.name,
                    item.season?.let { "S$it" }, item.episode?.let { "E$it" }).joinToString(" · ")
                else -> item.year?.toString()
            }
            val poster = ServerArtwork.reference(source.id, item.id, "primary", item.primaryImageTag)
            val enabled = !opening && (item.isFolder || item.isVideo)
            val openItem: () -> Unit = {
                when {
                    direct && item.isFolder -> onFolder(item)
                    item.type == ItemType.SERIES -> onShow(item)
                    item.type == ItemType.SEASON -> onSeason(item)
                    item.isVideo -> {
                        opening = true
                        playFault = null
                        scope.launch {
                            try {
                                // 下一集 like the server's own clients: an episode queues the rest of
                                // the list it was opened from (its season, or the show's episodes
                                // flattened); a movie queues just itself.
                                val siblings = if (item.type == ItemType.EPISODE) rows.filter { it.isVideo } else listOf(item)
                                val queue = siblings.map { catalog.openVideo(source, session, it, show) }
                                val played = queue[siblings.indexOfFirst { it.id == item.id }.coerceAtLeast(0)]
                                onPlay(played, queue)
                            } catch (e: CancellationException) { throw e }
                            catch (e: Exception) { playFault = faultOf(e) }
                            finally { opening = false }
                        }
                    }
                    else -> Unit
                }
            }
            var menuOpen by remember { mutableStateOf(false) }
            val sound = LocalAudioEffectPlayer.current
            val longPress: (() -> Unit)? = if (item.isVideo) {
                { sound.playSystem(SpatialSoundEffect.OpLongPress); menuOpen = true }
            } else null
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).spatialHoverEffect()
                .combinedClickable(enabled = enabled, role = Role.Button, onClick = openItem, onLongClick = longPress).padding(4.dp)) {
                Box {
                    CatalogThumbnail(poster, large = true, folder = item.isFolder)
                    if (item.played) Icon(painterResource(R.drawable.ic_det_watched_fill), contentDescription = null,
                        tint = Color.White, modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).size(18.dp))
                }
                Text(item.name, maxLines = 2, overflow = TextOverflow.Ellipsis, style = PicoTheme.typography.bodyMedium)
                if (!subtitle.isNullOrBlank()) Text(subtitle, maxLines = 1, style = PicoTheme.typography.bodySmall)
            }
            if (menuOpen) {
                val markingWatched = !item.played
                Menu(
                    onDismissRequest = { menuOpen = false },
                    positionProvider = rememberMenuPositionProvider(
                        horizontalPlacement = HorizontalPlacement.center(),
                        verticalPlacement = VerticalPlacement.center(),
                    ),
                ) {
                    MenuItem(
                        title = { Text(stringResource(if (markingWatched) R.string.det_mark_watched else R.string.det_mark_unwatched)) },
                        leadingIcon = {
                            Icon(painterResource(if (markingWatched) R.drawable.ic_det_watched else R.drawable.ic_det_watched_fill),
                                contentDescription = null, tint = PicoTheme.colorScheme.labelPrimary, modifier = Modifier.size(20.dp))
                        },
                        onClick = {
                            menuOpen = false
                            val idx = rows.indexOfFirst { it.id == item.id }
                            if (idx >= 0) rows[idx] = item.copy(played = markingWatched)
                            scope.launch { runCatching { JellyfinPlayback(source.id, session, item.id).setPlayed(markingWatched) } }
                        },
                    )
                }
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            when {
                loading || opening -> DetailNote(stringResource(R.string.video_loading))
                fault != null -> Column {
                    DetailNote(sourceFaultText(fault!!, null))
                    DetailActionRow(stringResource(R.string.vid_retry), onClick = { attempt++ })
                }
                page.next != null -> DetailActionRow(stringResource(R.string.nav_more), onClick = { page.next?.let { page.offset = it } })
                rows.isEmpty() -> DetailNote(stringResource(R.string.fix_no_results_title))
            }
        }
    }
}


@Composable
private fun CatalogThumbnail(path: String?, large: Boolean = false, folder: Boolean = false) {
    val width = with(LocalDensity.current) { (if (large) 180.dp else 48.dp).roundToPx().coerceAtLeast(1) }
    val image by produceState(cachedArtwork(path, width), path, width) { value = decodeArtwork(path, width) }
    val shape = if (large) Modifier.fillMaxWidth().aspectRatio(2f / 3f) else Modifier.size(48.dp, 60.dp)
    Box(shape.clip(RoundedCornerShape(6.dp)).background(PicoTheme.colorScheme.fillTertiary), contentAlignment = Alignment.Center) {
        if (image == null && large) Icon(painterResource(if (folder) R.drawable.ic_line_folder else R.drawable.ic_pc_format), null)
        image?.let { Image(it, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
    }
}

/** The unified wall asks for the server's own views only when its filter is opened. */
@Composable
internal fun ServerLibraryFilter(source: MediaSourceConfig, select: (Item) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    var libraries by remember { mutableStateOf<List<Item>?>(null) }
    var fault by remember { mutableStateOf<SourceFault?>(null) }
    val catalog = remember { GlobalContext.get().get<JellyfinCatalog>() }
    DetailActionRow(stringResource(R.string.wall_server_libraries), description = source.name, onClick = { expanded = !expanded })
    if (!expanded) return
    LaunchedEffect(source, attempt) {
        if (libraries != null) return@LaunchedEffect
        fault = null
        try {
            libraries = catalog.browseDirect(catalog.open(source), null, null, "", 0, emptySet()).items
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { fault = faultOf(e) }
    }
    when {
        fault != null -> {
            DetailNote(sourceFaultText(fault!!, null))
            DetailActionRow(stringResource(R.string.vid_retry), onClick = { attempt++ })
        }
        libraries == null -> DetailNote(stringResource(R.string.video_loading))
        libraries!!.isEmpty() -> DetailNote(stringResource(R.string.fix_no_results_title))
        else -> Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            libraries!!.forEach { view ->
                Button(onClick = { select(view) }, colors = secondaryButtonColors()) { Text(view.name) }
            }
        }
    }
}

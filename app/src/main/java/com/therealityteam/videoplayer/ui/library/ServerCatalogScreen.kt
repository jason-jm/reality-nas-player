package com.therealityteam.videoplayer.ui.library

import androidx.compose.foundation.Image
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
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
import com.therealityteam.videoplayer.R
import com.therealityteam.videoplayer.data.model.MediaItem
import com.therealityteam.videoplayer.data.model.MediaSourceConfig
import com.therealityteam.videoplayer.data.source.JellyfinCatalog
import com.therealityteam.videoplayer.data.source.JellyfinClient
import com.therealityteam.videoplayer.data.source.JellyfinClient.Item
import com.therealityteam.videoplayer.data.source.JellyfinClient.ItemType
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
internal fun ServerCatalogScreen(route: ServerCatalogRoute, source: MediaSourceConfig, onBack: () -> Unit, onPlay: (MediaItem) -> Unit) {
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
                direct = direct, posters = route.library != null, parent = step.item, onFolder = { steps.add(CatalogStep(it)) },
                onShow = { show = it }, onSeason = { season = it }, onPlay = onPlay)
        }
    }
}

@Composable
private fun ServerCatalogPage(catalog: JellyfinCatalog, source: MediaSourceConfig, session: JellyfinClient.Session,
    term: String, type: ItemType, show: Item?, season: Item?, page: CatalogRows, direct: Boolean, posters: Boolean, parent: Item?,
    onFolder: (Item) -> Unit, onShow: (Item) -> Unit,
    onSeason: (Item) -> Unit, onPlay: (MediaItem) -> Unit) {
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
    LazyVerticalGrid(columns = if (posters) GridCells.Adaptive(140.dp) else GridCells.Fixed(1),
        modifier = Modifier.fillMaxSize(), state = page.scroll,
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(if (posters) 12.dp else 4.dp)) {
        if (playFault != null) item(span = { GridItemSpan(maxLineSpan) }) { DetailNote(sourceFaultText(playFault!!, null)) }
        items(rows, key = { it.id }) { item ->
            val subtitle = when (item.type) {
                ItemType.EPISODE -> listOfNotNull(item.seriesName ?: show?.name,
                    item.season?.let { "S$it" }, item.episode?.let { "E$it" }).joinToString(" · ")
                else -> item.year?.toString()
            }
            val poster = if (direct && parent == null && term.isBlank()) null else ServerArtwork.reference(source.id, item.id, "primary", item.primaryImageTag)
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
                                onPlay(catalog.openVideo(source, session, item, show))
                            } catch (e: CancellationException) { throw e }
                            catch (e: Exception) { playFault = faultOf(e) }
                            finally { opening = false }
                        }
                    }
                    else -> Unit
                }
            }
            if (posters) {
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).spatialHoverEffect()
                    .clickable(enabled = enabled, role = Role.Button, onClick = openItem).padding(4.dp)) {
                    CatalogThumbnail(poster, large = true, folder = item.isFolder)
                    Text(item.name, maxLines = 2, overflow = TextOverflow.Ellipsis, style = PicoTheme.typography.bodyMedium)
                    if (!subtitle.isNullOrBlank()) Text(subtitle, maxLines = 1, style = PicoTheme.typography.bodySmall)
                }
            } else DetailActionRow(title = item.name, description = subtitle?.takeIf { it.isNotBlank() },
                icon = if (item.isFolder && poster == null) R.drawable.ic_line_folder else null,
                leading = poster?.let { { CatalogThumbnail(it) } }, enabled = enabled, onClick = openItem)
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

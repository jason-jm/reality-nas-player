package com.therealityteam.videoplayer.ui.library

import androidx.compose.foundation.Image
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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

internal data class ServerCatalogRoute(val sourceId: String, val query: String = "", val show: Item? = null)

private class CatalogRows {
    val items = mutableStateListOf<Item>()
    val seen = mutableSetOf<String>()
    val scroll = androidx.compose.foundation.lazy.LazyListState()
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
    val steps = remember { mutableStateListOf(CatalogStep(route.show, route.query)) }
    val step = steps.last()
    val direct = source.directEmby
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
                parent = step.item, onFolder = { steps.add(CatalogStep(it)) },
                onShow = { show = it }, onSeason = { season = it }, onPlay = onPlay)
        }
    }
}

@Composable
private fun ServerCatalogPage(catalog: JellyfinCatalog, source: MediaSourceConfig, session: JellyfinClient.Session,
    term: String, type: ItemType, show: Item?, season: Item?, page: CatalogRows, parent: Item?,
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
            if ((source.directEmby || show == null) && term.isNotBlank() && offset == 0) delay(300)
            val result = if (source.directEmby) catalog.browseDirect(session, parent, show?.id, term, offset, page.seen)
                else catalog.browse(session, type, term, show?.id, season?.id, offset, page.seen)
            page.seen.addAll(result.items.map { it.id })
            rows.addAll(result.items)
            page.next = result.next
            page.loadedOffset = offset
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { fault = faultOf(e) }
        finally { loading = false }
    }
    LazyColumn(Modifier.fillMaxSize(), state = page.scroll, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (playFault != null) item { DetailNote(sourceFaultText(playFault!!, null)) }
        items(rows, key = { it.id }) { item ->
            val subtitle = when (item.type) {
                ItemType.EPISODE -> listOfNotNull(item.seriesName ?: show?.name,
                    item.season?.let { "S$it" }, item.episode?.let { "E$it" }).joinToString(" · ")
                else -> item.year?.toString()
            }
            val poster = if (source.directEmby && parent == null && term.isBlank()) null else ServerArtwork.reference(source.id, item.id, "primary", item.primaryImageTag)
            DetailActionRow(title = item.name, description = subtitle?.takeIf { it.isNotBlank() },
                icon = if (item.isFolder && poster == null) R.drawable.ic_line_folder else null,
                leading = poster?.let { { CatalogThumbnail(it) } }, enabled = !opening && (item.isFolder || item.isVideo), onClick = {
                when {
                    source.directEmby && item.isFolder -> onFolder(item)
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
            })
        }
        item {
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
private fun CatalogThumbnail(path: String) {
    val width = with(LocalDensity.current) { 48.dp.roundToPx().coerceAtLeast(1) }
    val image by produceState(cachedArtwork(path, width), path, width) { value = decodeArtwork(path, width) }
    Box(Modifier.size(48.dp, 60.dp).clip(RoundedCornerShape(6.dp))) {
        image?.let { Image(it, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
    }
}

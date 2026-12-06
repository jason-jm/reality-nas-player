package com.therealityteam.videoplayer.desktop.ui.library

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.therealityteam.videoplayer.data.model.MediaSourceConfig
import com.therealityteam.videoplayer.data.source.JellyfinClient
import com.therealityteam.videoplayer.data.source.JellyfinClient.ItemType
import com.therealityteam.videoplayer.data.source.ServerArtwork
import com.therealityteam.videoplayer.data.source.SourceFault
import com.therealityteam.videoplayer.data.source.faultOf
import com.therealityteam.videoplayer.desktop.i18n.LocalStrings
import com.therealityteam.videoplayer.desktop.ui.AppState
import com.therealityteam.videoplayer.desktop.ui.Page
import com.therealityteam.videoplayer.desktop.ui.components.*
import com.therealityteam.videoplayer.desktop.ui.images.rememberImage
import com.therealityteam.videoplayer.desktop.ui.sources.faultText
import com.therealityteam.videoplayer.desktop.ui.theme.Aura
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun ServerPage(state: AppState, page: Page.Server) {
    val sources by state.graph.sources.sources.collectAsState()
    val source = sources.firstOrNull { it.enabled && it.id == page.sourceId }
    if (source == null) {
        LaunchedEffect(page) { state.back() }
        return
    }
    key(source.id, source.uri, source.username, source.password, source.directEmby) {
        val s = LocalStrings.current
        var session by remember { mutableStateOf<JellyfinClient.Session?>(null) }
        var failure by remember { mutableStateOf<SourceFault?>(null) }
        var attempt by remember { mutableIntStateOf(0) }
        LaunchedEffect(attempt) {
            failure = null
            try { session = state.graph.catalog.open(source) }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { failure = faultOf(e) }
        }
        Column(Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val names = listOfNotNull(source.name, page.show?.name, page.season?.name) + page.path.map { it.name }
            Txt(names.joinToString(" › "), Aura.type.title2)
            if (page.show == null || source.directEmby) {
                AuraTextField(page.term, { state.replaceTop(page.copy(term = it)) }, Modifier.fillMaxWidth(), placeholder = s["search_hint"])
                if (!source.directEmby) Segmented(listOf(ItemType.SERIES to s["fix_kind_show"], ItemType.MOVIE to s["nav_movies"],
                    ItemType.EPISODE to s["catalog_episode_filter"]), page.type, { state.replaceTop(page.copy(type = it)) })
            }
            val current = session
            if (current != null) {
                val history = remember(current) { mutableMapOf<Page.Server, ServerListing>() }
                val listing = remember(page, current) {
                    history.keys.removeAll { !state.isInHistory(it) }
                    history.getOrPut(page) { ServerListing() }
                }
                key(listing) { ServerRows(state, page, source, current, listing) }
            }
            else if (failure != null) {
                Txt(faultText(failure!!, null, source, s))
                AuraButton(s["vid_retry"], { attempt++ })
            } else Txt(s["video_loading"])
        }
    }
}

private class ServerListing {
    val rows = mutableStateListOf<JellyfinClient.Item>()
    val seen = mutableSetOf<String>()
    val scroll = LazyListState()
    var offset by mutableIntStateOf(0)
    var next by mutableStateOf<Int?>(null)
    var loadedOffset: Int? = null
}

@Composable
private fun ServerRows(state: AppState, page: Page.Server, source: MediaSourceConfig, session: JellyfinClient.Session, listing: ServerListing) {
    val s = LocalStrings.current
    val scope = rememberCoroutineScope()
    val offset = listing.offset
    var attempt by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(listing.loadedOffset != offset) }
    var failure by remember { mutableStateOf<SourceFault?>(null) }
    var opening by remember { mutableStateOf(false) }
    LaunchedEffect(offset, attempt) {
        if (listing.loadedOffset == offset) return@LaunchedEffect
        failure = null
        loading = true
        try {
            if (page.show == null && offset == 0 && page.term.isNotBlank()) delay(300)
            val result = if (source.directEmby) state.graph.catalog.browseDirect(session, page.path.lastOrNull() ?: page.show,
                page.path.lastOrNull { it.type == ItemType.SERIES }?.id ?: page.show?.id, page.term, offset, listing.seen)
                else state.graph.catalog.browse(session, page.type, page.term, page.show?.id, page.season?.id, offset, listing.seen)
            listing.rows.addAll(result.items)
            listing.seen.addAll(result.items.map { it.id })
            listing.next = result.next
            listing.loadedOffset = offset
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { failure = faultOf(e) }
        finally { loading = false }
    }
    val titles = listing.rows.toList()
    val busy = loading || opening
    val error = failure
    val more = listing.next
    LazyColumn(Modifier.fillMaxSize(), state = listing.scroll, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        items(titles, key = { it.id }) { item ->
            Row(Modifier.fillMaxWidth().clickable(enabled = !opening && (item.isFolder || item.isVideo)) {
                when {
                    source.directEmby && item.isFolder -> state.go(page.copy(path = page.path + item, term = ""))
                    item.type == ItemType.SERIES -> state.go(page.copy(show = item))
                    item.type == ItemType.SEASON -> state.go(page.copy(season = item))
                    item.isVideo -> {
                        opening = true
                        scope.launch {
                            try { state.play(state.graph.catalog.openVideo(source, session, item, page.path.lastOrNull { it.type == ItemType.SERIES } ?: page.show), title = item.name) }
                            catch (e: CancellationException) { throw e }
                            catch (e: Exception) { state.toast(faultText(faultOf(e), null, source, s)) }
                            finally { opening = false }
                        }
                    }
                    else -> Unit
                }
            }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val ref = if (source.directEmby && page.path.isEmpty() && page.show == null && page.term.isBlank()) null else ServerArtwork.reference(source.id, item.id, "primary", item.primaryImageTag)
                val image by rememberImage(ref, 100)
                Box(Modifier.size(36.dp, 48.dp)) {
                    image?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                }
                Column {
                    Txt(item.name)
                    val detail = listOfNotNull(item.seriesName, item.season?.let { "S$it" }, item.episode?.let { "E$it" },
                        item.year?.toString()).joinToString(" · ")
                    if (detail.isNotEmpty()) Txt(detail, Aura.type.caption, Aura.colors.textSecondary)
                }
            }
        }
        item {
            when {
                busy -> Txt(s["video_loading"])
                error != null -> Column {
                    Txt(faultText(error, null, source, s))
                    AuraButton(s["vid_retry"], { attempt++ })
                }
                more != null -> AuraButton(s["nav_more"], { listing.offset = more })
                titles.isEmpty() -> Txt(s["fix_no_results_title"])
            }
        }
    }
}

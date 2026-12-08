package com.therealityteam.videoplayer

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import com.therealityteam.videoplayer.data.model.MediaSourceConfig
import com.therealityteam.videoplayer.data.model.SourceType
import com.therealityteam.videoplayer.data.repository.JsonMediaRepository
import com.therealityteam.videoplayer.data.repository.JsonSourceRepository
import com.therealityteam.videoplayer.data.scrape.*
import com.therealityteam.videoplayer.data.model.MediaItem
import com.therealityteam.videoplayer.data.model.MediaKind
import com.therealityteam.videoplayer.ui.library.LibraryGrouping
import com.therealityteam.videoplayer.data.model.MediaJson
import com.therealityteam.videoplayer.ui.library.LibraryPlatform
import com.therealityteam.videoplayer.ui.library.LibraryViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import com.therealityteam.videoplayer.data.source.*
import com.therealityteam.videoplayer.data.source.JellyfinClient.ItemType
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger

class ServerLibraryFeedbackTest {
    @get:Rule val temp = TemporaryFolder()
    private val client = JellyfinClient()
    private val query = "星际 & A+B/2"
    private val user = "test-user"
    private val token = "fixture-session-key"
    private fun row(id: String, type: String, name: String = id) =
        JSONObject().put("Id", id).put("Type", type).put("Name", name).put("ImageTags", JSONObject().put("Primary", "cover-1"))
    private fun page(rows: List<JSONObject>, total: Int? = null) =
        JSONObject().put("Items", JSONArray(rows)).apply { if (total != null) put("TotalRecordCount", total) }.toString()
    private fun HttpExchange.respond(body: String, status: Int = 200) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        sendResponseHeaders(status, bytes.size.toLong()); responseBody.use { it.write(bytes) }
    }
    private fun HttpExchange.params() = requestURI.rawQuery.orEmpty().split('&').filter { it.isNotBlank() }.associate {
        it.substringBefore('=') to URLDecoder.decode(it.substringAfter('='), "UTF-8")
    }
    private fun serve(handle: (HttpExchange) -> Unit, test: (String) -> Unit) {
        val failures = ConcurrentLinkedQueue<Throwable>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { ex ->
            try { handle(ex) } catch (e: Throwable) { failures.add(e); runCatching { ex.respond("bad request", 400) } }
            finally { ex.close() }
        }
        server.start()
        try { test("http://127.0.0.1:" + server.address.port + "/emby") }
        finally { server.stop(0); failures.peek()?.let { throw it } }
    }
    private fun source(base: String) = MediaSourceConfig("qa-source", SourceType.EMBY, "Test library", base)
    private fun HttpExchange.login() = respond(JSONObject().put("AccessToken", token)
        .put("User", JSONObject().put("Id", user)).toString())

    private fun engine(media: JsonMediaRepository) = temp.root.let { dir ->
        ScrapeEngine(TmdbMetadataClient(dir), ArtworkCache(dir) { _, _, _ -> null }, media,
            AniListClient(dir), BangumiClient(dir), OmdbClient(dir), JikanClient(dir), ImdbDatasetClient(dir))
    }

    @Test fun newServerMountsAreDirectAndLegacySourcesKeepTheirChoiceOnReload() {
        val cfg = source("http://localhost")
        assertTrue(cfg.directEmby)
        val legacy = MediaJson.source(cfg).apply { remove("includeInLibrary") }
        assertFalse(MediaJson.source(legacy).directEmby)
        assertTrue(MediaJson.source(MediaJson.source(cfg)).directEmby)
        val jellyfin = MediaSourceConfig("jf", SourceType.JELLYFIN, "Jellyfin", cfg.uri)
        assertTrue(jellyfin.directEmby)
        assertTrue(MediaJson.source(MediaJson.source(jellyfin)).directEmby)
        val oldJellyfin = MediaJson.source(jellyfin).apply { remove("includeInLibrary") }
        assertTrue(MediaJson.source(oldJellyfin).includeInLibrary)
        assertFalse(cfg.copy(type = SourceType.PLEX).directEmby)
        val saved = JsonSourceRepository(temp.root)
        saved.upsert(MediaJson.source(legacy))
        assertFalse(JsonSourceRepository(temp.root).get(cfg.id)!!.directEmby)
        saved.setIncludeInLibrary(cfg.id, false)
        saved.updateSession(cfg, "renewed", user)
        assertTrue(JsonSourceRepository(temp.root).get(cfg.id)!!.directEmby)
        assertEquals("renewed", JsonSourceRepository(temp.root).get(cfg.id)!!.token)
    }

    @Test fun directMountFollowsServerOrderAndOnlyRequestsTheOpenedPageOrSearch() {
        val calls = mutableListOf<String>()
        val total = 15753
        serve({ ex ->
            val q = ex.params()
            val path = ex.requestURI.path
            calls.add(path)
            if (!path.endsWith("AuthenticateByName"))
                assertTrue(ex.requestHeaders.getFirst("X-Emby-Authorization").contains(token))
            when (path) {
                "/emby/Users/AuthenticateByName" -> ex.login()
                "/emby/Users/$user/Views" -> ex.respond(page(listOf(row("concert","UserView","演唱会"),
                    row("custom","CollectionFolder","我的分类"),row("cinema","Folder","电影"))))
                "/emby/Users/$user/Items" -> {
                    assertFalse("SortBy" in q || "IncludeItemTypes" in q)
                    assertEquals("concert", q["ParentId"])
                    if ("SearchTerm" in q) {
                        assertEquals(query, q["SearchTerm"]); assertEquals("true", q["Recursive"])
                        ex.respond(page(listOf(row("collection","BoxSet")),1))
                    } else {
                        assertEquals("false", q["Recursive"]); assertEquals("40", q["Limit"])
                        val start = q.getValue("StartIndex").toInt()
                        ex.respond(page((start until start + 7).map { row("film-$it", "Movie") },total))
                    }
                }
                else -> fail("Unopened library or image requested: $path")
            }
        }) { base -> runBlocking {
            val source = source(base); val sources = JsonSourceRepository(temp.root)
            val media = JsonMediaRepository(temp.root); val scrape = engine(media)
            val scanner = SourceScanner(media,sources,scrape,emptyList(),JellyfinSource(client))
            val vm = LibraryViewModel(media,scrape,scanner,sources,object : LibraryPlatform {
                override val filesDir = temp.root
                override val installedAt = 0L
                override fun localScanDirs() = emptyList<String>()
                override fun keepWorking() {}
            })
            vm.addSource(source)
            val catalog = JellyfinCatalog(client,sources,media)
            val session = catalog.open(source)
            val views = catalog.browseDirect(session,null,null,"",0,emptySet())
            assertEquals(listOf("演唱会","我的分类","电影"), views.items.map { it.name })
            assertTrue(views.items.all { it.isFolder })
            assertEquals(2,calls.size)
            scanner.scanAll(); scanner.discover(source.copy(includeInLibrary = true))
            assertEquals(2,calls.size)
            val view = views.items.first()
            val page1 = catalog.browseDirect(session,view,null,"",0,emptySet())
            assertEquals(7,page1.next); assertEquals(3,calls.size); assertTrue(media.all().isEmpty())
            val hits = catalog.browseDirect(session,view,null,query,0,emptySet())
            assertTrue(hits.items.single().isFolder)
            val page2 = catalog.browseDirect(session,view,null,"",page1.next!!,page1.items.mapTo(HashSet()) { it.id })
            assertEquals("film-7",page2.items.first().id)
            val selected = catalog.openVideo(source,session,page1.items.first())
            media.setFavorite(selected.id,true); media.updateProgress(selected.id,42000,100000)
            sources.setIncludeInLibrary(source.id,true)
            withTimeout(5000) { vm.groups.first { it.any { c -> c.representative.id == selected.id } } }
            vm.setIncludeInLibrary(source.id,false)
            withTimeout(5000) { vm.groups.first { it.isEmpty() } }
            val personal = withTimeout(5000) { vm.directPersonalCards.first { it.isNotEmpty() } }.single().representative
            assertTrue(personal.favorite); assertEquals(42000L,personal.progress.positionMs)
            val replay = catalog.openVideo(source,session,page1.items.first())
            assertEquals(selected.id,replay.id); assertTrue(replay.favorite); assertEquals(42000L,replay.progress.positionMs)
            assertTrue(scanner.indexedItems().isEmpty()); assertEquals(5,calls.size)
        } }
    }

    @Test fun directLibrariesAndMixedSearchSkipPhotosAndKeepTheServerOffset() {
        serve({ ex ->
            val q = ex.params()
            when {
                ex.requestURI.path.endsWith("AuthenticateByName") -> ex.login()
                ex.requestURI.path.endsWith("/Views") -> ex.respond(page(listOf(
                    row("album","CollectionFolder").put("CollectionType","photos"),
                    row("family","CollectionFolder").put("CollectionType","homevideos"))))
                else -> {
                    assertEquals("family", q["ParentId"])
                    assertEquals("Photo,PhotoAlbum", q["ExcludeItemTypes"])
                    val result = when (q["StartIndex"]) {
                        "0" -> listOf(row("portrait","Photo"),row("folder","PhotoAlbum").put("IsFolder",true))
                        "2" -> listOf(row("holiday","Video"),row("unknown","BaseItem").put("MediaType","Photo"))
                        else -> error("Unexpected page")
                    }
                    ex.respond(page(result,4))
                }
            }
        }) { base -> runBlocking {
            val cfg = source(base)
            val sources = JsonSourceRepository(temp.root).also { it.upsert(cfg) }
            val catalog = JellyfinCatalog(client,sources,JsonMediaRepository(temp.root))
            val session = catalog.open(cfg)
            val library = catalog.browseDirect(session,null,null,"",0,emptySet()).items.single()
            assertEquals("family", library.id)
            val first = catalog.browseDirect(session,library,null,"holiday",0,emptySet())
            assertTrue(first.items.isEmpty())
            assertEquals(2, first.next)
            val last = catalog.browseDirect(session,library,null,"holiday",first.next!!,emptySet())
            assertEquals(listOf("holiday"), last.items.map { it.id })
            assertNull(last.next)
        } }
    }

    @Test fun directRootSearchCanOpenACollectionAndANativeVideoWithoutIndexingSiblings() {
        val routes = mutableListOf<String>()
        serve({ ex ->
            val q = ex.params()
            routes.add(ex.requestURI.path)
            if (ex.requestURI.path.endsWith("AuthenticateByName")) ex.login() else {
                assertEquals("/emby/Users/$user/Items",ex.requestURI.path)
                if ("SearchTerm" in q) {
                    assertEquals(query,q["SearchTerm"]); assertFalse("ParentId" in q)
                    ex.respond(page(listOf(row("set","BoxSet")),1))
                } else {
                    assertEquals("set",q["ParentId"]); assertEquals("false",q["Recursive"])
                    ex.respond(page(listOf(row("recital","MusicVideo").put("MediaType","Video")),1))
                }
            }
        }) { base -> runBlocking {
            val cfg = source(base)
            val sources = JsonSourceRepository(temp.root).also { it.upsert(cfg) }
            val media = JsonMediaRepository(temp.root)
            val online = JellyfinCatalog(client,sources,media)
            val session = online.open(cfg)
            val set = online.browseDirect(session,null,null,query,0,emptySet()).items.single()
            val video = online.browseDirect(session,set,null,"",0,emptySet()).items.single()
            assertTrue(media.all().isEmpty())
            val opened = online.openVideo(cfg,session,video)
            media.setFavorite(opened.id,true)
            // A concert recording can be absent from a later movie-only index.
            media.updateServerItems(cfg.id,emptyList(),complete = true,keepEpisodes = true,keepPersonal = true)
            assertTrue(media.get(opened.id)!!.favorite)
            assertEquals(3,routes.size)
        } }
    }

    @Test fun switchingToDirectDuringAScanDiscardsThePageAndStopsAllLaterRequests() {
        val inFlight = CountDownLatch(1); val releasePage = CountDownLatch(1)
        val offsets = mutableListOf<Int>()
        serve({ ex ->
            if (ex.requestURI.path.endsWith("AuthenticateByName")) ex.login() else {
                offsets.add(ex.params().getValue("StartIndex").toInt())
                inFlight.countDown()
                check(releasePage.await(5,TimeUnit.SECONDS))
                ex.respond(page(listOf(row("first","Movie")),15753))
            }
        }) { base -> runBlocking {
            val cfg = source(base).copy(includeInLibrary = true)
            val sources = JsonSourceRepository(temp.root); sources.upsert(cfg)
            val media = JsonMediaRepository(temp.root)
            val scanner = SourceScanner(media,sources,engine(media),emptyList(),JellyfinSource(client))
            val running = async(Dispatchers.IO) { scanner.scan(cfg) }
            try {
                assertTrue(inFlight.await(5,TimeUnit.SECONDS))
                sources.setIncludeInLibrary(cfg.id,false)
                // Even switching back before the old HTTP response arrives cannot revive that scan.
                sources.setIncludeInLibrary(cfg.id,true)
            } finally { releasePage.countDown() }
            assertEquals(0,running.await())
            sources.setIncludeInLibrary(cfg.id,false)
            assertEquals(0,scanner.scan(cfg)); assertEquals(0,scanner.scanAll())
            assertEquals(listOf(0),offsets); assertTrue(media.all().isEmpty())
        } }
    }

    @Test fun overlappingMoviePagesCannotRemoveFilmsFromTheLastCompleteIndex() {
        var unstable = false
        var unstablePasses = 0
        var recoverOnPass = Int.MAX_VALUE
        serve({ ex ->
            if (ex.requestURI.path.endsWith("AuthenticateByName")) ex.login() else {
                val offset = ex.params().getValue("StartIndex").toInt()
                if (unstable && offset == 0) unstablePasses++
                val ids = when {
                    offset == 0 -> listOf("a", "b")
                    unstable && unstablePasses < recoverOnPass -> listOf("b", "d")
                    else -> listOf("c", "d")
                }
                ex.respond(page(ids.map { row(it, "Movie") }, 4))
            }
        }) { base -> runBlocking {
            val cfg = source(base).copy(includeInLibrary = true)
            val sources = JsonSourceRepository(temp.root).apply { upsert(cfg) }
            val db = JsonMediaRepository(temp.root)
            val scanner = SourceScanner(db, sources, engine(db), emptyList(), JellyfinSource(client))
            assertEquals(4, scanner.discover(cfg))
            val before = db.all().map { it.id }.toSet()
            unstable = true
            assertThrows(SourceException::class.java) { runBlocking { scanner.discover(cfg) } }
            val reopened = JsonMediaRepository(temp.root)
            withTimeout(5_000) { reopened.loaded.first { it } }
            assertEquals(before, reopened.all().map { it.id }.toSet())
            assertEquals(2, unstablePasses)
            recoverOnPass = unstablePasses + 2
            assertEquals(4, scanner.discover(cfg))
            assertEquals(recoverOnPass, unstablePasses)
            assertEquals(before, db.all().map { it.id }.toSet())
        } }
    }

    @Test fun switchingToDirectBeforeAnHttpRetryStopsTheRetryAtTheTransport() {
        val arrived = CountDownLatch(1)
        val switched = CountDownLatch(1)
        val requests = AtomicInteger()
        serve({ ex ->
            if (ex.requestURI.path.endsWith("AuthenticateByName")) ex.login() else {
                if (requests.incrementAndGet() == 1) {
                    arrived.countDown()
                    check(switched.await(5, TimeUnit.SECONDS))
                    ex.respond("busy", 503)
                } else ex.respond(page(listOf(row("late", "Movie")), 1))
            }
        }) { base -> runBlocking {
            val cfg = source(base).copy(includeInLibrary = true)
            val sources = JsonSourceRepository(temp.root).apply { upsert(cfg) }
            val db = JsonMediaRepository(temp.root)
            val scanner = SourceScanner(db, sources, engine(db), emptyList(), JellyfinSource(client))
            val scanning = async(Dispatchers.IO) { scanner.discover(cfg) }
            try {
                assertTrue(arrived.await(5, TimeUnit.SECONDS))
                sources.setIncludeInLibrary(cfg.id, false)
            } finally { switched.countDown() }
            assertEquals(0, scanning.await())
            assertEquals(1, requests.get())
            assertTrue(db.all().isEmpty())
        } }
    }

    @Test fun cappedCaseSensitiveServerScansEveryFilmAndDownloadsOnlyTheVisiblePoster() {
        val total = 15753
        val cap = 137
        val starts = mutableListOf<Int>()
        val images = AtomicInteger()
        serve({ ex ->
            when (ex.requestURI.path) {
                "/emby/Users/AuthenticateByName" -> ex.login()
                "/emby/Users/$user/Items" -> {
                    val p = ex.params()
                    assertEquals(setOf("Recursive","IncludeItemTypes","Fields","EnableImages","StartIndex","Limit","SortBy","SortOrder"), p.keys)
                    assertEquals("Movie", p["IncludeItemTypes"]); assertEquals("true", p["Recursive"])
                    assertEquals("SortName", p["SortBy"]); assertEquals("Ascending", p["SortOrder"])
                    assertTrue(ex.requestHeaders.getFirst("X-Emby-Authorization").contains(token))
                    val start = p.getValue("StartIndex").toInt()
                    starts.add(start)
                    ex.respond(page((start until minOf(start + cap, total)).map { row("film-$it", "Movie") }, total))
                }
                "/emby/Items/film-0/Images/Primary" -> {
                    assertTrue(ex.requestHeaders.getFirst("Authorization").contains(token))
                    images.incrementAndGet(); ex.respond("fixture artwork")
                }
                else -> fail("Unexpected route " + ex.requestURI.path)
            }
        }) { base -> runBlocking {
            val cfg = source(base)
            val scan = JellyfinSource(client).listMatched(cfg)
            assertEquals((0 until total step cap).toList(), starts)
            assertEquals(total, scan.items.map { it.id }.distinct().size)
            assertEquals("film-15752", scan.items.last().title)
            assertEquals(0, images.get())
            val ref = scan.items.first().posterPath!!
            assertFalse(ref.contains(token)); assertTrue(ServerArtwork.isReference(ref))
            val cache = ArtworkCache(temp.root) { _, _, _ -> null }
            val paths = (1..12).map { async { ServerArtwork.resolve(ref, cache) { cfg.copy(token = scan.token) } } }.awaitAll()
            assertEquals(1, paths.distinct().size); assertTrue(java.io.File(paths.first()!!).isFile)
            assertEquals(1, images.get())
        } }
    }

    @Test fun jellyfinReusesOneSessionForConcurrentActionsAndRenewsARevokedToken() {
        val logins = AtomicInteger()
        val valid = java.util.concurrent.atomic.AtomicReference("")
        serve({ ex ->
            when (ex.requestURI.path) {
                "/emby/Users/AuthenticateByName" -> {
                    val token = "issued-${logins.incrementAndGet()}"
                    valid.set(token)
                    ex.respond(JSONObject().put("AccessToken", token).put("User", JSONObject().put("Id", user)).toString())
                }
                "/emby/Users/Me" -> {
                    if (ex.requestHeaders.getFirst("Authorization").contains("Token=\"${valid.get()}\""))
                        ex.respond(JSONObject().put("Id", user).toString())
                    else ex.respond("expired", 401)
                }
                else -> error(ex.requestURI.path)
            }
        }) { base -> runBlocking {
            val cfg = source(base).copy(type = SourceType.JELLYFIN, username = "viewer", password = "old")
            val sources = JsonSourceRepository(temp.root).apply { upsert(cfg) }
            suspend fun openBoth() = (1..2).map { async(Dispatchers.IO) { client.open(cfg, sources).token } }.awaitAll()
            assertEquals(listOf("issued-1", "issued-1"), openBoth())
            valid.set("revoked")
            assertEquals(listOf("issued-2", "issued-2"), openBoth())
            val updated = requireNotNull(sources.get(cfg.id)).copy(password = "new")
            sources.upsert(updated)
            assertNull(sources.get(cfg.id)?.token)
            assertThrows(SourceException::class.java) { runBlocking { client.open(cfg, sources) } }
            assertEquals("issued-3", client.open(updated, sources).token)
            assertEquals(3, logins.get())
        } }
    }

    @Test fun mixedShelfMatchesAnIndependentManifestWithVariableCapsAndNoTotal() {
        val random = kotlin.random.Random(631)
        val ids = (0 until 20_003).shuffled(random).map { "event-$it" }
        var served = 0
        var requests = 0
        serve({ ex ->
            if (ex.requestURI.path.endsWith("AuthenticateByName")) ex.login() else {
                assertTrue("scan fetched an image or series", ex.requestURI.path.endsWith("/Items"))
                val params = ex.params()
                assertEquals("Movie", params.getValue("IncludeItemTypes"))
                val start = params.getValue("StartIndex").toInt()
                assertEquals(served, start)
                val end = minOf(ids.size, start + random.nextInt(13, 245))
                val rows = ids.subList(start, end).map { row(it, "Movie", "现場 & Live ＋ $it") }
                served = end
                requests++
                ex.respond(page(rows))
            }
        }) { base -> runBlocking {
            val movies = JellyfinSource(client).listMatched(source(base)).items
            assertEquals(ids, movies.map { JellyfinClient.itemIdOf(it.path) })
            assertEquals(ids.size, served)
            val twin = movies.first().let { it.copy(sourceId = "second-server", id = "second-movie") }
            val local = listOf(1, 2).map { ep ->
                val name = "Field Journal S01E0$ep.mkv"
                MediaItem(
                    id = "local-$ep", sourceId = "files", path = "/Movies/Field Journal/Season 1/$name",
                    fileName = name, title = "Field Journal", showTitle = "Field Journal", season = 1, episode = ep,
                    kind = MediaKind.EPISODE)
            }
            val shelf = (movies + twin + local).shuffled(kotlin.random.Random(42))
            val start = System.nanoTime()
            val cards = LibraryGrouping.group(shelf)
            val elapsedMs = (System.nanoTime() - start) / 1_000_000
            assertEquals(movies.size + 2, cards.size)
            assertEquals(shelf.map { it.id }.toSet(), cards.flatMap { card -> card.items.map { it.id } }.toSet())
            assertEquals(local.map { it.id }, cards.single { it.items.size == 2 }.items.map { it.id })
            println("Mixed shelf: ${ids.size} movies, $requests pages, ${cards.size} cards in ${elapsedMs}ms")
        } }
    }

    @Test fun onlineSearchAndSeasonBrowsingOnlyPersistTheEpisodeOpenedByTheViewer() {
        val routes = mutableListOf<String>()
        serve({ ex ->
            val p = ex.params()
            routes.add(ex.requestURI.path)
            when (ex.requestURI.path) {
                "/emby/Users/AuthenticateByName" -> ex.login()
                "/emby/Users/$user/Items" -> {
                    assertEquals(query, p["SearchTerm"])
                    val type = p.getValue("IncludeItemTypes")
                    assertFalse(type.contains(','))
                    ex.respond(page(listOf(row(type, type)), 1))
                }
                "/emby/Shows/Series/Seasons" -> {
                    assertEquals(user, p["UserId"])
                    val number = p.getValue("StartIndex").toInt() + 1
                    assertTrue(number in 1..2)
                    ex.respond(page(listOf(row("s$number", "Season")), 2))
                }
                "/emby/Shows/Series/Episodes" -> {
                    assertEquals("s2", p["SeasonId"]); assertEquals(user, p["UserId"])
                    ex.respond(page(listOf(row("ep1","Episode").put("SeriesId","Series").put("SeriesName","QA show")), 1))
                }
                else -> fail("Unexpected route " + ex.requestURI.path)
            }
        }) { base -> runBlocking {
            val cfg = source(base)
            val sources = JsonSourceRepository(temp.root)
            sources.upsert(cfg)
            val media = JsonMediaRepository(temp.root)
            val online = JellyfinCatalog(client, sources, media)
            val session = online.open(cfg)
            listOf(ItemType.SERIES,ItemType.MOVIE,ItemType.EPISODE).forEach { type ->
                assertEquals(type, client.titles(session, type, term = query).items.single().type)
            }
            val firstSeason = online.browse(session, ItemType.SERIES, "", "Series", null, 0, emptySet())
            val secondSeason = online.browse(session, ItemType.SERIES, "", "Series", null, requireNotNull(firstSeason.next), setOf("s1"))
            assertEquals(listOf("s1","s2"), (firstSeason.items + secondSeason.items).map { it.id })
            assertNull(secondSeason.next)
            assertTrue(routes.none { it.endsWith("Episodes") })
            val episode = client.episodes(session, "Series","s2").items.single()
            assertTrue(media.all().isEmpty())
            val selected = online.openVideo(cfg, session, episode)
            media.setFavorite(selected.id, true); media.updateProgress(selected.id, 1234, 90000)
            media.updateServerItems(cfg.id, emptyList(), complete = true, keepEpisodes = true)
            assertTrue(online.openVideo(cfg, session, episode).favorite)
            assertEquals(1234L, media.get(selected.id)!!.progress.positionMs)
            assertEquals(1, media.all().size)
            assertTrue(selected.path.endsWith("/Videos/ep1/stream?static=true"))
            assertEquals(token, sources.get(cfg.id)?.token)
            sources.remove(cfg.id)
            assertThrows(SourceException::class.java) { runBlocking { online.openVideo(cfg, session, episode) } }
        } }
    }

    @Test fun indexedShowsRespectShortSeasonPagesEvenWhenTheServerOmitsTheTotal() {
        val offsets = mutableListOf<Int>()
        serve({ ex ->
            val offset = ex.params()["StartIndex"]?.toInt() ?: 0
            offsets += offset
            val seasons = listOf("s1", "s2", "s3").drop(offset).take(1)
            ex.respond(page(seasons.map { row(it, "Season") }))
        }) { base -> runBlocking {
            val session = JellyfinClient.Session(base, user, token)
            val catalog = JellyfinCatalog(client, JsonSourceRepository(temp.root), JsonMediaRepository(temp.root))
            val ids = linkedSetOf<String>()
            var start = 0
            do {
                val calls = offsets.size
                val part = catalog.browse(session, ItemType.SERIES, "", "show", null, start, ids)
                assertEquals("Only fetch the requested page", calls + 1, offsets.size)
                ids.addAll(part.items.map { it.id })
                start = part.next ?: break
            } while (true)
            assertEquals(listOf("s1", "s2", "s3"), ids.toList())
            assertEquals(listOf(0, 1, 2, 3), offsets)
        } }
    }

    @Test fun rawRowsDriveOffsetsAndAnUnknownTotalOrRepeatedPageCannotLoseFilms() {
        val starts = mutableListOf<Int>()
        serve({ ex ->
            val start = ex.params().getValue("StartIndex").toInt()
            starts.add(start)
            ex.respond(page(when (start) { 0 -> listOf(row("a","Movie"), JSONObject()); 2 -> listOf(row("b","Movie")); else -> emptyList() }))
        }) { base -> runBlocking {
            val ids = mutableListOf<String>()
            client.forEachOfType(JellyfinClient.Session(base,user,token), ItemType.MOVIE) { ids.add(it.id) }
            assertEquals(listOf("a","b"), ids)
            assertEquals(listOf(0,2,3), starts)
        } }
        assertThrows(SourceException::class.java) { JellyfinClient.Page(emptyList(),0,100).next(50) }
        serve({ it.respond(page(listOf(row("same", "Movie")), 50)) }) { base ->
            assertThrows(SourceException::class.java) { runBlocking {
                client.forEachOfType(JellyfinClient.Session(base,user,token), ItemType.MOVIE) {}
            } }
        }
    }

    @Test fun privateHeadersNeverFollowArtworkOrCatalogueRedirectsToAnotherOrigin() {
        val remoteHits = AtomicInteger()
        serve({ ex ->
            assertNull(ex.requestHeaders.getFirst("Authorization")); assertNull(ex.requestHeaders.getFirst("X-Emby-Authorization"))
            remoteHits.incrementAndGet()
            ex.respond(if (ex.requestURI.path.endsWith("catalog")) page(emptyList(),0) else "fixture bytes")
        }) { cdn ->
            serve({ ex ->
                assertTrue(ex.requestHeaders.getFirst("X-Emby-Authorization").contains(token))
                val suffix = if (ex.requestURI.path.endsWith("Items")) "catalog" else "cover"
                ex.responseHeaders.add("Location", "$cdn/$suffix"); ex.sendResponseHeaders(302,-1)
            }) { base -> runBlocking {
                val ref = ServerArtwork.reference("qa-source","film","primary","v1")!!
                val cache = ArtworkCache(temp.root) { _, _, _ -> null }
                assertNotNull(ServerArtwork.resolve(ref, cache) { source(base).copy(token = token) })
                assertTrue(client.titles(JellyfinClient.Session(base,user,token), ItemType.SERIES).items.isEmpty())
                assertEquals(2,remoteHits.get())
            } }
        }
    }

    @Test fun smbAuthFallbackRecognizesOnlyTheMissingSessionKey() {
        fun failure(message: String, owner: String, method: String) = NullPointerException(message).also {
            it.stackTrace = arrayOf(StackTraceElement(owner, method, "Test.java", 1))
        }
        val owner = "com.hierynomus.smbj.connection.SMBSessionBuilder"
        assertTrue(isMissingSmbSessionKey(IllegalStateException(failure("Key.getEncoded() on null",owner,"deriveKey"))))
        assertFalse(isMissingSmbSessionKey(failure("Key.getEncoded() on null","other.Library","deriveKey")))
        assertFalse(isMissingSmbSessionKey(failure("missing folder",owner,"send")))
    }
}

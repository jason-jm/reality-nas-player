package com.therealityteam.videoplayer.desktop

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.printToString
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runDesktopComposeUiTest
import com.sun.net.httpserver.HttpServer
import com.therealityteam.videoplayer.data.model.MediaSourceConfig
import com.therealityteam.videoplayer.data.model.SourceType
import com.therealityteam.videoplayer.desktop.i18n.LocalStrings
import com.therealityteam.videoplayer.desktop.i18n.Strings
import com.therealityteam.videoplayer.desktop.ui.AppState
import com.therealityteam.videoplayer.desktop.ui.Page
import com.therealityteam.videoplayer.desktop.ui.library.ServerPage
import com.therealityteam.videoplayer.desktop.ui.library.WallPage
import com.therealityteam.videoplayer.desktop.ui.theme.AuraTheme
import com.therealityteam.videoplayer.ui.library.LibSection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class ServerCatalogUiTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun indexedSourceStillOpensAShowFromTheTvShelf() = checkCatalogue(direct = false)
    @Test fun directSourceFollowsTheServerViewAndPlaysOnlyTheSelectedSeason() = checkCatalogue(direct = true)

    private fun checkCatalogue(direct: Boolean) = runDesktopComposeUiTest(1100, 750) {
        val routes = CopyOnWriteArrayList<String>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { ex ->
            val path = ex.requestURI.path
            routes.add(ex.requestURI.toString())
            val body = when (path) {
                "/Users/AuthenticateByName" -> """{"AccessToken":"fixture","User":{"Id":"viewer"}}"""
                "/Users/viewer/Views" -> """{"Items":[{"Id":"concert","Type":"UserView","Name":"Concerts"}]}"""
                "/Users/viewer/Items" -> if (direct && ex.requestURI.rawQuery.contains("StartIndex=0")) {
                    """{"Items":[{"Id":"other","Type":"Folder","Name":"Earlier title"}],"TotalRecordCount":2}"""
                } else """{"Items":[{"Id":"s","Type":"Series","Name":"Orbit QA"}],"TotalRecordCount":${if (direct) 2 else 1}}"""
                "/Shows/s/Seasons" -> """{"Items":[{"Id":"one","Type":"Season","Name":"First season"},{"Id":"two","Type":"Season","Name":"Second season"}],"TotalRecordCount":2}"""
                "/Shows/s/Episodes" -> """{"Items":[{"Id":"e","Type":"Episode","Name":"Selected episode"}],"TotalRecordCount":1}"""
                else -> "{}"
            }.toByteArray()
            ex.sendResponseHeaders(200, body.size.toLong()); ex.responseBody.use { it.write(body) }; ex.close()
        }
        server.start()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val graph = AppGraph(temp.root)
            graph.sources.upsert(MediaSourceConfig("qa", SourceType.EMBY, "QA", "http://127.0.0.1:" + server.address.port, includeInLibrary = !direct))
            val state = AppState(graph, scope)
            state.show(if (direct) LibSection.ALL else LibSection.TV)
            setContent {
                CompositionLocalProvider(LocalStrings provides Strings.forLanguage("en")) {
                    AuraTheme(true) {
                        when (val p = state.page) {
                            is Page.Server -> ServerPage(state, p)
                            else -> WallPage(state, emptyList(), emptyList(), true, true, 150f, { emptyList() }, {}, {})
                        }
                    }
                }
            }
            suspend fun awaitUi(label: String, ready: () -> Boolean) {
                val deadline = System.nanoTime() + 10_000_000_000L
                while (!ready()) {
                    check(System.nanoTime() < deadline) { "Missing $label after $routes\n${onRoot().printToString()}" }
                    // Let the HTTP continuation and the Compose dispatcher both run between assertions.
                    kotlinx.coroutines.withContext(Dispatchers.IO) { kotlinx.coroutines.delay(15) }
                    awaitIdle()
                }
            }
            suspend fun click(title: String) {
                awaitUi(title) { onAllNodesWithText(title).fetchSemanticsNodes().isNotEmpty() }
                onNodeWithText(title).performClick()
            }
            if (direct) {
                click("QA")
                click("Concerts")
                click(Strings.forLanguage("en")["nav_more"])
                assertTrue(routes.none { it.startsWith("/Users/viewer/Items") && "ParentId=concert" !in it })
            } else click("Browse series on QA")
            click("Orbit QA")
            if (direct) {
                awaitUi("opened show") { onAllNodesWithText("Second season").fetchSemanticsNodes().isNotEmpty() }
                runOnUiThread { state.back() }
                click("Orbit QA")
                assertEquals(2, routes.count { it.startsWith("/Users/viewer/Items") && "ParentId=concert" in it })
            }
            click("Second season")
            click("Selected episode")
            awaitUi("playback") { state.playing != null }
            assertTrue(state.playing!!.item.path.endsWith("/Videos/e/stream?static=true"))
            assertEquals("Orbit QA", state.playing!!.item.showTitle)
            assertEquals(1, graph.media.all().size)
            val episodes = routes.filter { it.startsWith("/Shows/s/Episodes") }
            assertEquals(1, episodes.size)
            assertTrue("SeasonId=two" in episodes.single())
        } finally {
            scope.cancel()
            server.stop(0)
        }
    }
}

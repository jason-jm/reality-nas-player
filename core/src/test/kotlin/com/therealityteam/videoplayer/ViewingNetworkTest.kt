package com.therealityteam.videoplayer

import com.sun.net.httpserver.HttpServer
import com.therealityteam.videoplayer.data.model.MediaSourceConfig
import com.therealityteam.videoplayer.data.model.SourceType
import com.therealityteam.videoplayer.data.source.JellyfinPlayback
import java.net.InetSocketAddress
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ViewingNetworkTest {
    private data class Call(val method: String, val url: String, val auth: String?, val body: String)
    private fun server(reply: (Call) -> Pair<Int, String>, test: suspend (String) -> Unit) {
        val http = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        http.createContext("/") { exchange ->
            val call = Call(exchange.requestMethod, exchange.requestURI.toString(),
                exchange.requestHeaders.getFirst("Authorization"), exchange.requestBody.reader().use { it.readText() })
            val (code, body) = reply(call)
            val bytes = body.toByteArray()
            exchange.sendResponseHeaders(code, if (bytes.isEmpty()) -1 else bytes.size.toLong())
            exchange.responseBody.use { if (bytes.isNotEmpty()) it.write(bytes) }
        }
        http.start()
        try { runBlocking { test("http://127.0.0.1:" + http.address.port) } } finally { http.stop(0) }
    }

    private fun source(base: String) = MediaSourceConfig("source", SourceType.JELLYFIN, "House", base,
        token = "unit-ticket", serverUserId = "viewer")

    @Test fun modernReadAndThreeWritesUseOneAccountAndKeepBackwardSeeks() {
        val calls = mutableListOf<Call>()
        server({ call ->
            calls += call
            if (call.method == "GET") 200 to """{"UserData":{"PlaybackPositionTicks":453670000},"RunTimeTicks":9000000000}"""
            else 204 to ""
        }) { base ->
            val config = source(base)
            val ticket = requireNotNull(JellyfinPlayback.forItem(config, "$base/Videos/movie/stream?static=true"))
            assertEquals(45367L, ticket.resume()?.positionMs)
            ticket.report(JellyfinPlayback.Event.START, 45367, false)
            ticket.report(JellyfinPlayback.Event.PROGRESS, 168001, true)
            ticket.report(JellyfinPlayback.Event.STOP, 61003, true)
            assertEquals(listOf("/Items/movie?UserId=viewer", "/Sessions/Playing", "/Sessions/Playing/Progress",
                "/Sessions/Playing/Stopped"), calls.map { it.url })
            assertTrue(calls.all { it.auth?.contains("unit-ticket") == true && "unit-ticket" !in it.url })
            val bodies = calls.drop(1).map { JSONObject(it.body) }
            assertEquals(listOf(453670000L,1680010000L,610030000L), bodies.map { it.getLong("PositionTicks") })
            assertEquals(setOf(ticket.playSessionId), bodies.map { it.getString("PlaySessionId") }.toSet())
            assertTrue(bodies.all { it.getString("ItemId") == "movie" })
            assertFalse(ticket.belongsTo(config.copy(serverUserId = "other")))
            assertFalse(ticket.belongsTo(config.copy(enabled = false)))
            assertNull(JellyfinPlayback.forItem(config, "https://other/Videos/movie/stream"))
        }
    }

    @Test fun oldServerAndMissingOrResetProgressStayDistinct() {
        val reads = mutableListOf<String>()
        server({ call ->
            reads += call.url
            if (call.url.startsWith("/Items/")) 404 to ""
            else when (call.url.substringAfterLast('/')) {
                "missing" -> 200 to """{"UserData":{}}"""
                "short" -> 200 to """{"UserData":{"PlaybackPositionTicks":105000000}}"""
                "rewatched" -> 200 to """{"RunTimeTicks":30000000,"UserData":{"PlaybackPositionTicks":30000000}}"""
                else -> 403 to ""
            }
        }) { base ->
            suspend fun read(id: String) = JellyfinPlayback.forItem(source(base), "$base/Videos/$id/stream")!!.resume()
            assertNull(read("missing"))
            assertEquals(10500L, read("short")?.positionMs)
            assertEquals(0L, read("rewatched")?.positionMs)
            assertNull(read("forbidden"))
            assertEquals(8, reads.size)
            assertTrue(reads.contains("/Users/viewer/Items/short"))
        }
    }
}

package com.therealityteam.videoplayer.data.playback

import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.HttpURLConnection
import java.net.URI

class ExternalStreamTest {
    @get:Rule val tmp = TemporaryFolder()
    private val server = LocalStreamServer(independent = true)
    private val name = "片段 # + 100%.mp4"

    @After fun close() = server.shutdown()

    private fun request(url: String, range: String? = null, method: String = "GET"): HttpURLConnection =
        (URI(url).toURL().openConnection(java.net.Proxy.NO_PROXY) as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 4000
            readTimeout = 8000
            if (range != null) setRequestProperty("Range", range)
        }

    @Test fun headIsMetadataOnlyAndRangesArePrecise() {
        val data = ByteArray(257) { it.toByte() }
        val f = tmp.newFile().also { it.writeBytes(data) }
        val url = server.externalUrl(f.path, name, null, null)
        assertTrue(url.startsWith("http://127.0.0.1:"))
        assertFalse(url.contains("#"))
        assertEquals(name, URI(url).path.substringAfterLast('/'))
        val head = request(url, method = "HEAD")
        assertEquals(200, head.responseCode)
        assertEquals(257L, head.contentLengthLong)
        assertEquals(0, head.inputStream.use { it.readBytes().size })
        assertArrayEquals(data, request(url).inputStream.use { it.readBytes() })
        for ((range, expected) in mapOf("0-0" to 0..0, "10-14" to 10..14, "248-" to 248..256, "-3" to 254..256, "253-400" to 253..256, "-900" to 0..256)) {
            val conn = request(url, "bytes=$range")
            assertEquals(206, conn.responseCode)
            assertEquals("bytes " + expected.first + "-" + expected.last + "/257", conn.getHeaderField("Content-Range"))
            assertArrayEquals(data.sliceArray(expected), conn.inputStream.use { it.readBytes() })
        }
        for (range in listOf("100-12", "-0", "257-", "-", "99999999999999999999-", "1-x", "0-1,2-3")) {
            val conn = request(url, "bytes=$range")
            assertEquals(416, conn.responseCode)
            assertEquals("bytes */257", conn.getHeaderField("Content-Range"))
        }
        assertEquals(405, request(url, method = "POST").responseCode)
        assertEquals(404, request(url.substringBeforeLast('/').substringBeforeLast('/') + "/other/sample.mp4").responseCode)
        server.shutdown()
        assertTrue(runCatching { request(url).responseCode }.isFailure)
    }

    @Test fun theSessionIsPrivateToOneFileAndCannotInvalidateTheNextOne() {
        val source = tmp.newFile().also { it.writeBytes(byteArrayOf(3, 7, 42)) }
        val other = LocalStreamServer(independent = true)
        try {
            val first = server.externalUrl(source.path, name, null, null)
            val second = other.externalUrl(source.path, name, null, null)
            assertNotEquals(URI(first).path, URI(second).path)
            assertFalse(first.contains(source.name))
            assertTrue(runCatching { server.externalUrl(source.path, name, null, null) }.isFailure)
            server.shutdown()
            assertArrayEquals(source.readBytes(), request(second).inputStream.use { it.readBytes() })
        } finally {
            other.shutdown()
        }
    }

    @Test fun emptyFilesFailBeforeHandoff() {
        val empty = tmp.newFile()
        assertTrue(runCatching { server.externalUrl(empty.path, name, null, null) }.isFailure)
    }
}

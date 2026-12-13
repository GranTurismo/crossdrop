package com.crossdrop.core

import com.crossdrop.core.protocol.FileMeta
import com.crossdrop.core.share.HttpShareServer
import com.crossdrop.core.transfer.OutgoingFile
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.net.Socket

/** The short address: `http://<ip>:<port>/` asks for the 6-digit code and opens the share. */
class ShareCodeTest {

    private val token = "0123456789abcdef0123456789abcdef"
    private val code = "482913"
    private val payload = "hello computer".toByteArray()
    private val files = listOf(
        OutgoingFile(FileMeta("hello.txt", payload.size.toLong(), "text/plain")) { ByteArrayInputStream(payload) },
    )
    private var clock = 1_000_000L
    private var server: HttpShareServer? = null

    private fun start(withCode: String? = code): HttpShareServer =
        HttpShareServer(files, "TestPhone", token, code = withCode, now = { clock }).also { it.start(); server = it }

    @After
    fun tearDown() { server?.close() }

    private class Reply(val status: Int, val headers: Map<String, String>, val body: String)

    /** A raw request, so the Host header is ours and redirects aren't followed. */
    private fun request(path: String, host: String? = "127.0.0.1:${server!!.port}", method: String = "GET"): Reply {
        Socket("127.0.0.1", server!!.port).use { s ->
            val head = buildString {
                append("$method $path HTTP/1.1\r\n")
                if (host != null) append("Host: $host\r\n")
                append("Connection: close\r\n\r\n")
            }
            s.getOutputStream().write(head.toByteArray(Charsets.ISO_8859_1))
            val raw = String(s.getInputStream().readBytes(), Charsets.UTF_8)
            val (top, body) = raw.split("\r\n\r\n", limit = 2).let { it[0] to it.getOrElse(1) { "" } }
            val lines = top.split("\r\n")
            val headers = lines.drop(1).associate { it.substringBefore(':').trim().lowercase() to it.substringAfter(':').trim() }
            return Reply(lines[0].split(" ")[1].toInt(), headers, body)
        }
    }

    @Test
    fun `the short address asks for the code and the right code opens the share`() {
        start()
        val page = request("/")
        assertEquals(200, page.status)
        assertTrue(page.body.contains("Enter the code"))
        assertTrue(page.body.contains("class=\"msg\""))                 // no message yet
        assertTrue(page.headers["content-security-policy"]!!.contains("default-src 'none'"))
        assertEquals("no-referrer", page.headers["referrer-policy"])

        val ok = request("/?code=$code")
        assertEquals(303, ok.status)
        assertEquals("/$token/", ok.headers["location"])
        assertEquals(200, request("/$token/").status)
        assertEquals(303, request("/?code=482+913").status)            // typed with a space
        assertEquals(303, request("/?code=482%20913").status)
        // Persian and Arabic keyboards type their own digits
        assertEquals(303, request("/?code=" + java.net.URLEncoder.encode("۴۸۲ ۹۱۳", "UTF-8")).status)
        assertEquals(303, request("/?code=" + java.net.URLEncoder.encode("٤٨٢٩١٣", "UTF-8")).status)
    }

    @Test
    fun `a wrong code is refused and five lock that computer out for a minute`() {
        start()
        val wrong = request("/?code=111111")
        assertEquals(403, wrong.status)
        assertTrue(wrong.body.contains(HttpShareServerMessages.WRONG))
        repeat(4) { request("/?code=111111") }
        val locked = request("/?code=$code")                           // even the right code waits
        assertEquals(429, locked.status)
        assertTrue(locked.body.contains(HttpShareServerMessages.LOCKED))
        clock += 61_000
        assertEquals(303, request("/?code=$code").status)
    }

    @Test
    fun `after twenty wrong codes the short address stops opening the share`() {
        val srv = start()
        repeat(4) {
            repeat(5) { request("/?code=000000") }
            clock += 61_000
        }
        assertTrue(srv.stats().codeClosed)
        val closed = request("/?code=$code")
        assertEquals(403, closed.status)
        assertTrue(closed.body.contains(HttpShareServerMessages.CLOSED))
        assertEquals(200, request("/$token/").status)                   // the full link still works
    }

    @Test
    fun `a code of the wrong length is answered without counting as a guess`() {
        val srv = start()
        repeat(10) { assertEquals(400, request("/?code=12345").status) }
        assertEquals(303, request("/?code=$code").status)
        assertFalse(srv.stats().codeClosed)
        assertEquals(200, request("/?code=").status)                     // empty: just the page
    }

    @Test
    fun `a page that rebinds its own name to the phone gets nothing`() {
        start()
        assertEquals(404, request("/", host = "evil.example.com").status)
        assertEquals(404, request("/?code=$code", host = "evil.example.com:${server!!.port}").status)
        assertEquals(200, request("/", host = "192.168.1.23:8090").status)
        assertEquals(200, request("/", host = "phone.local").status)
        assertEquals(200, request("/", host = null).status)
    }

    @Test
    fun `a share without a code has no short address`() {
        start(withCode = null)
        assertEquals(404, request("/").status)
        assertEquals(404, request("/?code=$code").status)
        assertEquals(200, request("/$token/").status)
    }

    @Test
    fun `codes and tokens`() {
        repeat(200) {
            val c = HttpShareServer.newCode()
            assertEquals(6, c.length)
            assertTrue(c.all(Char::isDigit))
        }
        assertEquals(32, HttpShareServer.newToken().length)
        assertEquals("482 913", HttpShareServer.formatCode("482913"))
    }
}

/** The server's English messages, so the tests don't repeat the wording. */
private object HttpShareServerMessages {
    const val WRONG = "That code didn't work."
    const val LOCKED = "Wait a minute"
    const val CLOSED = "this code no longer works"
}

package com.crossdrop.core

import com.crossdrop.core.crypto.SessionIdentity
import com.crossdrop.core.vault.FileVaultFs
import com.crossdrop.core.vault.PinThrottle
import com.crossdrop.core.vault.VaultClient
import com.crossdrop.core.vault.VaultFs.VaultError
import com.crossdrop.core.vault.VaultServer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.File
import java.net.Socket
import java.nio.file.Files

/**
 * What the 2026-12-11 test round found missing in the Kotlin drive (the Swift twin already had it):
 * a Host/Origin guard against cross-site pages and DNS rebinding, and a passcode lockout on the native
 * (app-to-app) session, shared with the browser/WebDAV one.
 */
class VaultGuardTest {

    private lateinit var root: File
    private var server: VaultServer? = null

    @Before fun setUp() {
        root = Files.createTempDirectory("vault-guard").toFile()
        File(root, "pic.png").writeBytes(ByteArray(64) { it.toByte() })
    }

    @After fun tearDown() {
        server?.close()
        root.deleteRecursively()
    }

    private fun serve(writable: Boolean = true, pin: String? = null): VaultServer =
        VaultServer(FileVaultFs(root), SessionIdentity(), { "GuardHost" },
            writable = writable, pin = pin, instanceId = "guardinstance1")
            .also { it.start(); server = it }

    private data class Resp(val code: Int, val body: String)

    /** One raw HTTP/1.1 request; [host] null sends no Host header. */
    private fun req(method: String, path: String, host: String? = "192.168.1.20:8080",
                    headers: Map<String, String> = emptyMap(), body: ByteArray? = null): Resp {
        Socket("127.0.0.1", server!!.port).use { s ->
            s.soTimeout = 10_000
            val sb = StringBuilder("$method $path HTTP/1.1\r\n")
            if (host != null) sb.append("Host: $host\r\n")
            sb.append("Connection: close\r\n")
            headers.forEach { (k, v) -> sb.append("$k: $v\r\n") }
            sb.append("Content-Length: ${body?.size ?: 0}\r\n\r\n")
            val out = s.getOutputStream()
            out.write(sb.toString().toByteArray(Charsets.ISO_8859_1))
            if (body != null) out.write(body)
            out.flush()
            val raw = String(s.getInputStream().readBytes(), Charsets.UTF_8)
            return Resp(raw.substringAfter(' ').substringBefore(' ').toInt(), raw.substringAfter("\r\n\r\n"))
        }
    }

    private fun multipart(name: String, bytes: ByteArray): Pair<String, ByteArray> {
        val b = "----guard${System.nanoTime()}"
        val head = "--$b\r\nContent-Disposition: form-data; name=\"f\"; filename=\"$name\"\r\n" +
            "Content-Type: application/octet-stream\r\n\r\n"
        val body = head.toByteArray() + bytes + "\r\n--$b--\r\n".toByteArray()
        return "multipart/form-data; boundary=$b" to body
    }

    // ------------------------------------------------------------------ Host / Origin --

    @Test fun `a page on another site cannot upload into an open writable drive`() {
        serve(writable = true)
        val (type, body) = multipart("evil.txt", "pwned".toByteArray())
        // What a plain <form method=post enctype=multipart/form-data> on any site sends: no preflight.
        val r = req("POST", "/upload?path=/", headers = mapOf("Content-Type" to type, "Origin" to "https://evil.example"), body = body)
        assertEquals(403, r.code)
        assertFalse(File(root, "evil.txt").exists())
        // The drive's own page (same origin) still uploads.
        val ok = req("POST", "/upload?path=/", headers = mapOf("Content-Type" to type, "Origin" to "http://192.168.1.20:8080"), body = body)
        assertEquals(200, ok.code)
        assertTrue(File(root, "evil.txt").exists())
    }

    @Test fun `cross-site write verbs are refused, WebDAV clients without Origin are not`() {
        serve(writable = true)
        val evil = mapOf("Origin" to "http://attacker.test")
        assertEquals(403, req("PUT", "/x.txt", headers = evil, body = "x".toByteArray()).code)
        assertEquals(403, req("MKCOL", "/dir", headers = evil).code)
        assertEquals(403, req("DELETE", "/pic.png", headers = evil).code)
        assertEquals(403, req("MOVE", "/pic.png", headers = evil + ("Destination" to "/m.png")).code)
        assertTrue(File(root, "pic.png").exists())
        assertFalse(File(root, "x.txt").exists())
        // "null" (sandboxed iframe, file://) is not our page either
        assertEquals(403, req("MKCOL", "/dir", headers = mapOf("Origin" to "null")).code)
        // Finder / Explorer send no Origin
        assertEquals(201, req("MKCOL", "/dir").code)
        assertEquals(201, req("PUT", "/y.txt", body = "y".toByteArray()).code)
        // reads stay open to other origins (the page itself makes them; nothing changes)
        assertEquals(200, req("GET", "/api/fs?path=/", headers = evil).code)
    }

    @Test fun `a rebinding page's public host name is refused, local names and addresses are not`() {
        serve(writable = false)
        assertEquals(403, req("GET", "/api/fs?path=/", host = "evil.example.com").code)
        assertEquals(403, req("GET", "/", host = "rebind.attacker.test:8080").code)
        assertEquals(200, req("GET", "/api/fs?path=/", host = "192.168.1.20:8080").code)
        assertEquals(200, req("GET", "/api/fs?path=/", host = "[fe80::1]:8080").code)
        assertEquals(200, req("GET", "/api/fs?path=/", host = "my-phone.local:8080").code)
        assertEquals(200, req("GET", "/api/fs?path=/", host = "localhost:8080").code)
        assertEquals(200, req("GET", "/api/fs?path=/", host = "DESKTOP-PC").code)
        assertEquals(200, req("GET", "/api/fs?path=/", host = null).code)   // HTTP/1.0 style
    }

    @Test fun `MOVE and COPY refuse a destination on another server`() {
        serve(writable = true)
        assertEquals(502, req("COPY", "/pic.png", headers = mapOf("Destination" to "http://10.9.9.9:8080/c.png")).code)
        assertFalse(File(root, "c.png").exists())
        assertEquals(201, req("COPY", "/pic.png", headers = mapOf("Destination" to "http://192.168.1.20:8080/c.png")).code)
        assertEquals(201, req("MOVE", "/c.png", headers = mapOf("Destination" to "/d.png")).code)
        assertTrue(File(root, "d.png").exists())
    }

    // ---------------------------------------------------------------------- JSON --

    @Test fun `api stat is valid JSON`() {
        serve(writable = false)
        val r = req("GET", "/api/stat?path=/pic.png")
        assertEquals(200, r.code)
        val o = Json.parseToJsonElement(r.body).jsonObject     // was {{...}} before
        assertEquals("pic.png", o["name"]!!.jsonPrimitive.content)
        assertEquals("64", o["size"]!!.jsonPrimitive.content)
    }

    // ------------------------------------------------------------- passcode lockout --

    private fun client() = VaultClient("127.0.0.1", server!!.port, SessionIdentity(), "guesser", "guesserid0001")

    @Test fun `guessing the passcode over the app connection locks the guesser out of both surfaces`() {
        serve(writable = true, pin = "4821")
        repeat(PinThrottle.MAX_STRIKES) { i ->
            try { client().connect("%04d".format(i)); fail("wrong pin accepted") }
            catch (e: VaultError) { assertEquals(401, e.code) }
        }
        // Now locked: even the right code is refused, with a clear "wait" instead of a silent drop.
        try { client().connect("4821"); fail("locked client got in") }
        catch (e: VaultError) { assertEquals(429, e.code) }
        // The browser/WebDAV side of the same drive counts the same guesses.
        assertEquals(429, req("GET", "/api/fs?path=/&pin=4821").code)
    }

    @Test fun `browser guesses lock the app connection too`() {
        serve(writable = false, pin = "4821")
        repeat(PinThrottle.MAX_STRIKES) { assertEquals(401, req("GET", "/api/fs?path=/&pin=000$it").code) }
        try { client().connect("4821"); fail("locked client got in") }
        catch (e: VaultError) { assertEquals(429, e.code) }
    }

    @Test fun `the right passcode still works and resets the count`() {
        serve(writable = false, pin = "4821")
        repeat(PinThrottle.MAX_STRIKES - 1) {
            try { client().connect("1111"); fail() } catch (e: VaultError) { assertEquals(401, e.code) }
        }
        client().apply { connect("4821"); assertTrue(ls("/").isNotEmpty()); close() }
        // the count started over: four more misses don't lock yet
        repeat(PinThrottle.MAX_STRIKES - 1) {
            try { client().connect("2222"); fail() } catch (e: VaultError) { assertEquals(401, e.code) }
        }
        client().apply { connect("4821"); close() }
    }

    // ------------------------------------------------------------------ the throttle --

    @Test fun `throttle locks per client, globally, and lets go after a minute`() {
        var now = 1_000_000L
        val t = PinThrottle { now }
        repeat(PinThrottle.MAX_STRIKES) { assertFalse(t.record("10.0.0.1", ok = false)) }
        try { t.record("10.0.0.1", ok = true); fail("locked client checked") } catch (e: VaultError) { assertEquals(429, e.code) }
        try { t.checkLocked("::ffff:10.0.0.1"); fail("mapped form escaped") } catch (e: VaultError) { assertEquals(429, e.code) }
        t.checkLocked("10.0.0.2")
        now += PinThrottle.LOCKOUT_MS
        assertTrue(t.record("10.0.0.1", ok = true))

        // many addresses, a few guesses each: the global budget trips for everyone
        val g = PinThrottle { now }
        var tripped = false
        for (i in 0 until 100) {
            try { g.record("10.1.${i / 250}.${i % 250}", ok = false) } catch (e: VaultError) { tripped = true; break }
        }
        assertTrue(tripped)
        try { g.checkLocked("10.200.0.1"); fail("global lock missed a fresh address") } catch (e: VaultError) { assertEquals(429, e.code) }
    }

    @Test fun `throttle keys normalise addresses like the Swift twin`() {
        assertEquals("192.168.1.5", PinThrottle.key("192.168.1.5"))
        assertEquals("192.168.1.5", PinThrottle.key("::ffff:192.168.1.5"))
        assertEquals(PinThrottle.key("fe80::2%en0"), PinThrottle.key("fe80::1%en0"))
        assertEquals(PinThrottle.key("2001:db8:1:2:1::9"), PinThrottle.key("2001:db8:1:2:aaaa:bbbb:cccc:dddd"))
        assertNotEquals(PinThrottle.key("2001:db8:1:2::1"), PinThrottle.key("2001:db8:1:3::1"))
    }
}

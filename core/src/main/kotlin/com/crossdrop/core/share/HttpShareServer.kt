package com.crossdrop.core.share

import com.crossdrop.core.transfer.OutgoingFile
import com.crossdrop.core.vault.PinThrottle
import com.crossdrop.core.vault.VaultFs.VaultError
import com.crossdrop.core.vault.VaultHttp
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.CRC32

/**
 * Zero-dependency micro HTTP server: serves a self-contained web client plus
 * the shared files to any browser on the LAN — the "no app required" path.
 *
 * All routes live under a random capability token (`http://ip:port/<token>/`),
 * so only whoever scanned the QR knows the address. Nothing is served without
 * the token (404, not 403 — the surface is invisible).
 *
 *   GET /<token>/               single-file HTML client
 *   GET /<token>/manifest.json  {device, files[{i, name, size, mime, view}], zip}
 *   GET /<token>/status.json    live download counters (the page polls this)
 *   GET /<token>/f/<i>          file i (GET or HEAD, Content-Disposition: attachment)
 *   GET /<token>/v/<i>          photo i shown in the page (inline; only for [previewType] images,
 *                               so an iPhone can press-and-hold it into Photos). 404 for anything else.
 *   GET /<token>/all.zip        all files as an uncompressed ZIP
 *
 * A preview counts as a download: the photo's bytes did reach the other device.
 * Every response says nosniff, no-referrer (the token is in the URL) and files are CSP-sandboxed,
 * so a shared file can never run as a page under the share's address.
 *
 * **Short address** (when [code] is set): a computer can't scan the QR, and typing a 32-character token is a
 * chore, so `GET /` (no token) also answers with a small page that asks for a 6-digit [code]
 * (`/?code=482913`); the right code redirects to `/<token>/`. Guessing is braked like the drive's PIN
 * ([PinThrottle]: 5 misses lock a client for a minute) and capped: after [MAX_CODE_MISSES] wrong codes in all,
 * the code stops working for this share ([Stats.codeClosed]) and only the full link opens it, so the chance of
 * guessing it stays at most 20 in a million. The page only answers a `Host` that is an address or a local name
 * (DNS rebinding). Malformed codes (not 6 digits) are answered without counting. Swift twin: `HttpShareServer.swift`.
 */
class HttpShareServer(
    private val files: List<OutgoingFile>,
    private val deviceName: String,
    private val token: String,
    private val code: String? = null,
    private val now: () -> Long = System::currentTimeMillis,
    private val onEvent: (Event) -> Unit = {},
) : Closeable {

    enum class Event { CLIENT_CONNECTED, DOWNLOAD_STARTED, DOWNLOAD_DONE, DOWNLOAD_ABORTED, CODE_MISSED }

    /** [codeClosed]: too many wrong codes were tried; the short address no longer opens the share. */
    data class Stats(val downloadsStarted: Int, val downloadsDone: Int, val bytesServed: Long, val codeClosed: Boolean = false)

    var port: Int = 0; private set

    private val started = AtomicInteger()
    private val done = AtomicInteger()
    private val servedBytes = AtomicLong()
    private val codeThrottle = PinThrottle(now)
    private val codeMisses = AtomicInteger()

    private var listener: ServerSocket? = null
    private var acceptThread: Thread? = null
    private val pool = Executors.newCachedThreadPool { r ->
        Thread(r, "crossdrop-share").apply { isDaemon = true }
    }
    @Volatile private var running = false

    fun stats() = Stats(started.get(), done.get(), servedBytes.get(), code != null && codeMisses.get() >= MAX_CODE_MISSES)

    /** [preferredPort] (e.g. [SHORT_PORT], so the short address is easy to type) falls back to any free port. */
    fun start(preferredPort: Int = 0) {
        if (listener != null) return
        val server = if (preferredPort > 0) {
            runCatching { ServerSocket(preferredPort) }.getOrElse { ServerSocket(0) }
        } else ServerSocket(0)
        listener = server
        port = server.localPort
        running = true
        acceptThread = Thread({
            while (running) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                pool.execute { runCatching { handle(socket) } }
            }
        }, "crossdrop-share-accept").apply { isDaemon = true; start() }
    }

    override fun close() {
        running = false
        runCatching { listener?.close() }
        listener = null
        pool.shutdown()
    }

    // ------------------------------------------------------------ requests --

    private fun handle(socket: Socket) {
        socket.soTimeout = IO_TIMEOUT_MS
        socket.tcpNoDelay = true
        socket.use { s ->
            val input = s.getInputStream()
            val output = s.getOutputStream()
            val head = readHead(input) ?: return
            val parts = head.split("\r\n")
            val req = parts[0].split(" ")
            if (req.size < 2) return
            val method = req[0].uppercase()
            val rawPath = req[1].substringBefore('?')
            val path = urlDecode(rawPath)
            if (method != "GET" && method != "HEAD") {
                respond(output, 405, "Method Not Allowed", "text/plain", ByteArray(0), headOnly = true)
                return
            }
            if (path == "/" && code != null) {
                val host = parts.drop(1).firstOrNull { it.startsWith("host:", ignoreCase = true) }?.substringAfter(':')
                if (host != null && !VaultHttp.hostAllowed(host)) { notFound(output, method == "HEAD"); return }
                val sent = req[1].substringAfter('?', "").split('&')
                    .firstOrNull { it.startsWith("code=") }?.removePrefix("code=")
                codeEntry(sent?.let(::urlDecode), s.inetAddress?.hostAddress ?: "?", method == "HEAD", output)
                return
            }
            route(path, method == "HEAD", output)
        }
    }

    /** The short address: ask for the code, or check one and send the browser on to the share. */
    private fun codeEntry(sent: String?, client: String, headOnly: Boolean, output: OutputStream) {
        val expected = code ?: return notFound(output, headOnly)
        // Any script's digits count, as their value: a Persian or Arabic keyboard types ۴۸۲ or ٤٨٢ (Swift twin agrees).
        val digits = sent.orEmpty().mapNotNull { c -> Character.digit(c, 10).takeIf { it >= 0 }?.let { '0' + it } }
            .joinToString("")
        if (headOnly || sent == null || digits.isEmpty()) return codePage(output, 200, "OK", "", headOnly)
        if (codeMisses.get() >= MAX_CODE_MISSES) return codePage(output, 403, "Forbidden", MSG_CLOSED, headOnly)
        try {
            codeThrottle.checkLocked(client)
        } catch (_: VaultError) {
            return codePage(output, 429, "Too Many Requests", MSG_LOCKED, headOnly)
        }
        if (digits.length != expected.length) return codePage(output, 400, "Bad Request", MSG_LENGTH, headOnly)
        val ok = MessageDigest.isEqual(digits.toByteArray(), expected.toByteArray())
        val counted = try { codeThrottle.record(client, ok) } catch (_: VaultError) {
            return codePage(output, 429, "Too Many Requests", MSG_LOCKED, headOnly)
        }
        if (counted) {
            respond(output, 303, "See Other", "text/plain", ByteArray(0), headOnly, extra = mapOf("Location" to "/$token/"))
            return
        }
        val misses = codeMisses.incrementAndGet()
        onEvent(Event.CODE_MISSED)
        codePage(output, 403, "Forbidden", if (misses >= MAX_CODE_MISSES) MSG_CLOSED else MSG_WRONG, headOnly)
    }

    private fun codePage(output: OutputStream, status: Int, reason: String, message: String, headOnly: Boolean) {
        val html = codeTemplate().replace("{{MESSAGE}}", message)
            .replace("{{MESSAGE_CLASS}}", if (message.isEmpty()) "msg" else "msg on")
        respond(output, status, reason, "text/html; charset=utf-8", html.toByteArray(Charsets.UTF_8), headOnly,
            extra = mapOf("Content-Security-Policy" to CODE_PAGE_CSP))
    }

    private fun route(path: String, headOnly: Boolean, output: OutputStream) {
        when {
            path == "/$token" -> {
                // normalize to trailing-slash so relative links resolve under the token
                respond(output, 301, "Moved", "text/plain", ByteArray(0), headOnly,
                    extra = mapOf("Location" to "/$token/"))
            }
            path == "/$token/" || path == "/$token/index.html" -> {
                onEvent(Event.CLIENT_CONNECTED)
                respond(output, 200, "OK", "text/html; charset=utf-8", page(), headOnly)
            }
            path == "/$token/manifest.json" ->
                respond(output, 200, "OK", "application/json", manifest().toByteArray(Charsets.UTF_8), headOnly)
            path == "/$token/status.json" -> {
                val s = stats()
                val json = """{"started":${s.downloadsStarted},"done":${s.downloadsDone},"bytes":${s.bytesServed}}"""
                respond(output, 200, "OK", "application/json", json.toByteArray(Charsets.UTF_8), headOnly)
            }
            path.startsWith("/$token/f/") -> {
                val i = path.removePrefix("/$token/f/").toIntOrNull() ?: -1
                if (i !in files.indices) { notFound(output, headOnly); return }
                sendFile(files[i], headOnly, output)
            }
            path.startsWith("/$token/v/") -> {
                val i = path.removePrefix("/$token/v/").toIntOrNull() ?: -1
                val type = files.getOrNull(i)?.meta?.let { previewType(it.name, it.mime) }
                if (type == null) { notFound(output, headOnly); return }
                sendFile(files[i], headOnly, output, inlineType = type)
            }
            path == "/$token/all.zip" -> sendZip(headOnly, output)
            else -> notFound(output, headOnly)
        }
    }

    private fun manifest(): String {
        val zip = files.size > 1 && files.all { it.meta.size in 0 until ZIP64_LIMIT }
        return Json.encodeToString(
            ShareManifest(
                device = deviceName,
                files = files.mapIndexed { i, f ->
                    ShareFileEntry(i, f.meta.name, f.meta.size, f.meta.mime, previewType(f.meta.name, f.meta.mime) != null)
                },
                zip = zip,
            )
        )
    }

    // ------------------------------------------------------------- responses --

    private fun notFound(output: OutputStream, headOnly: Boolean) =
        respond(output, 404, "Not Found", "text/plain", "not found".toByteArray(), headOnly)

    private fun respond(
        output: OutputStream, code: Int, reason: String, contentType: String,
        body: ByteArray, headOnly: Boolean, extra: Map<String, String> = emptyMap(),
    ) {
        val sb = StringBuilder("HTTP/1.1 $code $reason\r\n")
        sb.append("Content-Type: ").append(contentType).append("\r\n")
        sb.append("Content-Length: ").append(body.size).append("\r\n")
        sb.append("Cache-Control: no-store\r\n")
        sb.append(SAFETY_HEADERS)
        sb.append("Connection: close\r\n")
        extra.forEach { (k, v) -> sb.append(k).append(": ").append(v).append("\r\n") }
        sb.append("\r\n")
        output.write(sb.toString().toByteArray(Charsets.ISO_8859_1))
        if (!headOnly) output.write(body)
        output.flush()
    }

    /** [inlineType] set = a photo preview: served inline with that (allow-listed) type instead of as a download. */
    private fun sendFile(file: OutgoingFile, headOnly: Boolean, output: OutputStream, inlineType: String? = null) {
        val meta = file.meta
        // CR/LF in a filename or MIME would split response headers.
        val safeName = meta.name.replace(Regex("[\r\n\\\\\"]"), "_")
        val safeMime = meta.mime?.takeIf { it.matches(Regex("[A-Za-z0-9!#$&^_.+*/-]+")) }
            ?: "application/octet-stream"
        val utf8Name = rfc5987(meta.name)
        val sb = StringBuilder("HTTP/1.1 200 OK\r\n")
        sb.append("Content-Type: ").append(inlineType ?: safeMime).append("\r\n")
        sb.append("Content-Length: ").append(meta.size).append("\r\n")
        sb.append("Content-Disposition: ").append(if (inlineType != null) "inline" else "attachment")
            .append("; filename=\"").append(safeName)
            .append("\"; filename*=UTF-8''").append(utf8Name).append("\r\n")
        sb.append(SAFETY_HEADERS).append("Content-Security-Policy: sandbox\r\n")
        sb.append("Connection: close\r\n\r\n")
        output.write(sb.toString().toByteArray(Charsets.ISO_8859_1))
        if (headOnly) { output.flush(); return }

        onEvent(Event.DOWNLOAD_STARTED)
        started.incrementAndGet()
        val ok = runCatching {
            file.open().use { pump(it, output, servedBytes) }
            output.flush()
        }.isSuccess
        if (ok) { done.incrementAndGet(); onEvent(Event.DOWNLOAD_DONE) }
        else onEvent(Event.DOWNLOAD_ABORTED)
    }

    /** All files as an uncompressed (STORED) zip — one tap for multi-file shares. */
    private fun sendZip(headOnly: Boolean, output: OutputStream) {
        if (files.isEmpty() || files.any { it.meta.size < 0 || it.meta.size >= ZIP64_LIMIT }) {
            respond(output, 413, "Too Large", "text/plain", "zip unavailable".toByteArray(), headOnly)
            return
        }
        if (headOnly) {
            respond(output, 200, "OK", "application/zip", ByteArray(0), headOnly = true)
            return
        }
        output.write("HTTP/1.1 200 OK\r\nContent-Type: application/zip\r\n".toByteArray(Charsets.ISO_8859_1))
        output.write("Content-Disposition: attachment; filename=\"crossdrop.zip\"\r\n${SAFETY_HEADERS}Connection: close\r\n\r\n".toByteArray(Charsets.ISO_8859_1))

        onEvent(Event.DOWNLOAD_STARTED)
        started.incrementAndGet()
        val ok = runCatching {
            val entries = dedupeNames(files.map { it.meta.name })
            // STORED with real header values (no data descriptors) — the most
            // compatible zip subset: java.util.zip, OS archivers, mobile
            // files apps all read it. Cost is one extra pass per file.
            val sums = files.map { crcOf(it) }
            val central = ByteArrayOutputStream()
            var offset = 0L
            for ((i, file) in files.withIndex()) {
                val name = entries[i].toByteArray(Charsets.UTF_8)
                val (crc, size) = sums[i]
                val local = ByteArrayOutputStream(30 + name.size)
                le32(local, 0x04034B50); le16(local, 20); le16(local, 0x0800) // UTF-8 names
                le16(local, 0); le16(local, dosTime()); le16(local, dosDate())
                le32(local, crc.toInt()); le32(local, size.toInt()); le32(local, size.toInt())
                le16(local, name.size); le16(local, 0); local.write(name)
                output.write(local.toByteArray())

                val written = pump(file.open(), output, servedBytes)

                le32(central, 0x02014B50); le16(central, 20); le16(central, 20)
                le16(central, 0x0800); le16(central, 0); le16(central, dosTime()); le16(central, dosDate())
                le32(central, crc.toInt()); le32(central, written.toInt()); le32(central, written.toInt())
                le16(central, name.size); le16(central, 0); le16(central, 0); le16(central, 0); le16(central, 0)
                le32(central, 0); le32(central, offset.toInt()); central.write(name)
                offset += local.size() + written
            }
            val cd = central.toByteArray()
            val eocd = ByteArrayOutputStream(22)
            le32(eocd, 0x06054B50); le16(eocd, 0); le16(eocd, 0)
            le16(eocd, files.size); le16(eocd, files.size)
            le32(eocd, cd.size); le32(eocd, offset.toInt()); le16(eocd, 0)
            output.write(cd); output.write(eocd.toByteArray()); output.flush()
        }.isSuccess
        if (ok) { done.incrementAndGet(); onEvent(Event.DOWNLOAD_DONE) }
        else onEvent(Event.DOWNLOAD_ABORTED)
    }

    // ----------------------------------------------------------------- util --

    /** Read up to blank line, capped — returns the raw header block or null. */
    private fun readHead(input: InputStream): String? {
        val buf = ByteArrayOutputStream()
        var b: Int
        var tail = 0
        while (buf.size() < MAX_HEAD) {
            b = input.read()
            if (b < 0) throw EOFException("client closed")
            buf.write(b)
            tail = if (b == '\r'.code || b == '\n'.code) tail + 1 else 0
            if (tail == 4) break
            if (b == '\n'.code && buf.size() >= 2 &&
                buf.toByteArray()[buf.size() - 2] == '\n'.code.toByte()) break
        }
        return String(buf.toByteArray(), Charsets.ISO_8859_1).takeIf { it.isNotBlank() }
    }

    private fun urlDecode(s: String): String {
        val out = ByteArrayOutputStream(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '%' && i + 2 < s.length) {
                // Tolerate malformed escapes — keep the '%' literally.
                runCatching { out.write(s.substring(i + 1, i + 3).toInt(16)) }
                    .onSuccess { i += 3 }
                    .onFailure { out.write(c.code); i++ }
            } else { out.write(c.code); i++ }
        }
        return String(out.toByteArray(), Charsets.UTF_8)
    }

    private fun rfc5987(name: String): String {
        val keep = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789!#$&+-.^_`|~"
        val sb = StringBuilder()
        name.toByteArray(Charsets.UTF_8).forEach { b ->
            val ch = b.toInt().toChar()
            if (ch in keep) sb.append(ch) else sb.append('%').append("%02X".format(b))
        }
        return sb.toString()
    }

    private fun dedupeNames(names: List<String>): List<String> {
        val seen = mutableSetOf<String>()
        return names.map { raw ->
            val clean = raw.substringAfterLast('/').substringAfterLast('\\').ifBlank { "file" }
            var n = clean
            var i = 1
            while (!seen.add(n)) {
                n = "${clean.substringBeforeLast('.')} ($i).${clean.substringAfterLast('.', "")}"
                i++
            }
            n
        }
    }

    private fun page(): ByteArray =
        (HttpShareServer::class.java.getResourceAsStream("/share.html")
            ?: error("share.html missing from classpath")).use { it.readBytes() }

    private fun codeTemplate(): String =
        (HttpShareServer::class.java.getResourceAsStream("/share-code.html")
            ?: error("share-code.html missing from classpath")).use { String(it.readBytes(), Charsets.UTF_8) }

    private fun pump(input: InputStream, output: OutputStream, counter: AtomicLong): Long {
        val buf = ByteArray(CHUNK); var n: Int; var total = 0L
        while (input.read(buf).also { n = it } >= 0) {
            output.write(buf, 0, n); total += n; counter.addAndGet(n.toLong())
        }
        return total
    }

    /** First pass for a zip entry: CRC-32 + true length (metadata can lie). */
    private fun crcOf(file: OutgoingFile): Pair<Long, Long> {
        val crc = CRC32()
        var size = 0L
        file.open().use {
            val buf = ByteArray(CHUNK); var n: Int
            while (it.read(buf).also { n = it } >= 0) { crc.update(buf, 0, n); size += n }
        }
        return crc.value to size
    }

    private fun le16(out: OutputStream, v: Int) { out.write(v and 0xFF); out.write((v ushr 8) and 0xFF) }
    private fun le32(out: OutputStream, v: Int) {
        out.write(v and 0xFF); out.write((v ushr 8) and 0xFF)
        out.write((v ushr 16) and 0xFF); out.write((v ushr 24) and 0xFF)
    }
    private fun dosTime(): Int { val c = java.util.Calendar.getInstance(); return (c.get(java.util.Calendar.HOUR_OF_DAY) shl 11) or (c.get(java.util.Calendar.MINUTE) shl 5) or (c.get(java.util.Calendar.SECOND) / 2) }
    private fun dosDate(): Int { val c = java.util.Calendar.getInstance(); return ((c.get(java.util.Calendar.YEAR) - 1980) shl 9) or ((c.get(java.util.Calendar.MONTH) + 1) shl 5) or c.get(java.util.Calendar.DAY_OF_MONTH) }

    @Serializable
    private data class ShareManifest(val device: String, val files: List<ShareFileEntry>, val zip: Boolean)

    /** `view` = the page may show it as a photo ([previewType] is not null). Always written (no default). */
    @Serializable
    private data class ShareFileEntry(val i: Int, val name: String, val size: Long, val mime: String?, val view: Boolean)

    companion object {
        private const val MAX_HEAD = 16 * 1024
        private const val CHUNK = 64 * 1024
        private const val IO_TIMEOUT_MS = 120_000
        private const val ZIP64_LIMIT = 0xFFFF_FFFFL
        // no-referrer: the capability token lives in the URL and must not leak through a link.
        private const val SAFETY_HEADERS = "X-Content-Type-Options: nosniff\r\nReferrer-Policy: no-referrer\r\n"

        /** The port the short address prefers (the drive has 8080). */
        const val SHORT_PORT = 8090
        const val CODE_LENGTH = 6
        /** Wrong codes, in all, after which the short address stops opening this share. */
        const val MAX_CODE_MISSES = 20

        // The code page is English, like the share page. No script runs on it; the form is plain HTML.
        private const val CODE_PAGE_CSP = "default-src 'none'; style-src 'unsafe-inline'; form-action 'self'; frame-ancestors 'none'"
        internal const val MSG_WRONG = "That code didn't work. Check the screen of the device that's sharing."
        internal const val MSG_LENGTH = "The code has 6 digits."
        internal const val MSG_LOCKED = "Too many wrong codes. Wait a minute, then try again."
        internal const val MSG_CLOSED = "Too many wrong codes were tried, so this code no longer works. Type the full link shown on the sharing device instead."

        private val random = SecureRandom()

        /** 16 random bytes as hex: the capability token in the share's full link. */
        fun newToken(): String = ByteArray(16).also { random.nextBytes(it) }.joinToString("") { "%02x".format(it) }

        /** A random [CODE_LENGTH]-digit code (leading zeros allowed). */
        fun newCode(): String = (1..CODE_LENGTH).joinToString("") { random.nextInt(10).toString() }

        /** "482913" → "482 913", easier to read off a screen. */
        fun formatCode(code: String): String =
            if (code.length == CODE_LENGTH) code.substring(0, 3) + " " + code.substring(3) else code

        private val PREVIEW_TYPES = setOf(
            "image/jpeg", "image/png", "image/gif", "image/webp", "image/heic", "image/heif", "image/avif",
        )
        private val PREVIEW_EXTENSIONS = mapOf(
            "jpg" to "image/jpeg", "jpeg" to "image/jpeg", "png" to "image/png", "gif" to "image/gif",
            "webp" to "image/webp", "heic" to "image/heic", "heif" to "image/heif", "avif" to "image/avif",
        )

        /**
         * The type a file may be shown inline with, or null. Only raster photo types from a fixed list
         * (never SVG or HTML, which can carry script); the sender's MIME string is never echoed as is.
         * Swift twin: `HttpShareServer.previewType`.
         */
        fun previewType(name: String, mime: String?): String? {
            val m = mime?.substringBefore(';')?.trim()?.lowercase()
            if (m != null && m in PREVIEW_TYPES) return m
            return PREVIEW_EXTENSIONS[name.substringAfterLast('.', "").lowercase()]
        }
    }
}

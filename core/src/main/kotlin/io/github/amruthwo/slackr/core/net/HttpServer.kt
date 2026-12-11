// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.core.net

import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.net.URLDecoder
import kotlin.concurrent.thread

/** Something to serve. [open] returns a stream starting at the given byte offset. */
class Source(
    val length: Long,
    val mime: String,
    val cache: CachePolicy = CachePolicy.REVALIDATE,
    /** For pacing browsers; 0 = don't pace. */
    val avgBytesPerSec: Long = 0,
    val open: (offset: Long) -> InputStream,
) {
    companion object {
        fun bytes(b: ByteArray, mime: String, cache: CachePolicy = CachePolicy.NEVER) =
            Source(b.size.toLong(), mime, cache) { off -> b.inputStream().also { it.skip(off) } }
    }
}

enum class CachePolicy { LONG, REVALIDATE, NEVER }

/** The biggest POST accepted (chat pictures and GIFs). */
const val MAX_UPLOAD = 8L shl 20

/** The biggest file a browser can add to the party (streamed to storage, not held in memory). */
const val MAX_FILE = 16L shl 30

/** POSTs to these paths are streamed: [HttpRequest.stream] instead of [HttpRequest.body]. */
val STREAMED_PATHS = setOf("/add-file")

data class HttpRequest(
    val method: String,
    val path: String,
    val query: Map<String, String>,
    val headers: Map<String, String>,
    val remoteAddress: String?,
    /** A POST's body (uploads), or null. */
    val body: ByteArray? = null,
    /** A streamed POST's body (see [STREAMED_PATHS]), exactly [length] bytes, or null. */
    val stream: InputStream? = null,
    val length: Long = 0,
) {
    val isBrowser get() = headers["user-agent"]?.contains("Mozilla") == true
}

sealed interface HttpResponse {
    class Body(val source: Source) : HttpResponse
    /** Fetch the same path from another peer and pass it through, Range and all. */
    class Proxy(val url: String) : HttpResponse
    class Status(val code: Int, val text: String) : HttpResponse
}

/**
 * Minimal HTTP/1.1 server (from RTH): files with Range support (players need it to seek), pass-through
 * proxying, and WebSocket upgrades at `/ws`. One thread per connection; a party has a handful of people.
 */
class HttpServer(
    private val port: Int,
    private val resolve: (HttpRequest) -> HttpResponse,
    private val onWebSocket: (Transport) -> Unit,
    private val log: (String) -> Unit = {},
) {
    @Volatile private var server: ServerSocket? = null
    val boundPort: Int get() = server?.localPort ?: port

    /** Binds now (throws if the port is taken), then accepts on a background thread. */
    fun start() {
        val ss = ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(port)) }
        server = ss
        thread(name = "http-$port", isDaemon = true) {
            try {
                while (!ss.isClosed) {
                    val socket = ss.accept()
                    thread(name = "http-conn", isDaemon = true) { handle(socket) }
                }
            } catch (e: Exception) {
                if (!ss.isClosed) log("http server stopped: $e")
            }
        }
    }

    fun stop() { runCatching { server?.close() } }

    private fun handle(socket: Socket) {
        try {
            socket.soTimeout = 30_000
            val input = socket.getInputStream()
            val requestLine = readLine(input) ?: return
            val headers = mutableMapOf<String, String>()
            while (true) {
                val h = readLine(input) ?: break
                if (h.isEmpty()) break
                val i = h.indexOf(':')
                if (i > 0) headers[h.substring(0, i).trim().lowercase()] = h.substring(i + 1).trim()
            }
            val parts = requestLine.split(' ')
            val method = parts.getOrNull(0) ?: return
            val target = parts.getOrNull(1) ?: return
            val path = target.substringBefore('?')
            val query = target.substringAfter('?', "").split('&').filter { '=' in it }.associate {
                it.substringBefore('=') to runCatching { URLDecoder.decode(it.substringAfter('='), "UTF-8") }.getOrDefault("")
            }
            val out = socket.getOutputStream()

            if (path == "/ws" && headers["upgrade"].equals("websocket", ignoreCase = true)) {
                val key = headers["sec-websocket-key"] ?: return respond(out, 400, "Bad Request")
                out.write(("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n" +
                    "Sec-WebSocket-Accept: ${WebSocketTransport.acceptKey(key)}\r\n\r\n").toByteArray(Charsets.US_ASCII))
                out.flush()
                socket.tcpNoDelay = true
                socket.soTimeout = 15_000
                onWebSocket(WebSocketTransport(socket, input))
                return
            }
            if (method != "GET" && method != "HEAD" && method != "POST") return respond(out, 405, "Method Not Allowed")
            var body: ByteArray? = null
            if (method == "POST" && path in STREAMED_PATHS) {
                val len = headers["content-length"]?.toLongOrNull() ?: return respond(out, 411, "Length Required")
                if (len < 0 || len > MAX_FILE) return respond(out, 413, "Too Large")
                socket.soTimeout = 60_000
                val bounded = Bounded(input, len)
                val req = HttpRequest(method, path, query, headers, socket.inetAddress?.hostAddress, stream = bounded, length = len)
                val r = resolve(req)
                // (Refused before reading it all: the answer goes back anyway, and the connection closes.)
                when (r) {
                    is HttpResponse.Status -> respond(out, r.code, r.text)
                    is HttpResponse.Body -> serve(req.copy(stream = null), r.source, out)
                    is HttpResponse.Proxy -> respond(out, 502, "Bad Gateway")
                }
                return
            }
            if (method == "POST") {
                val len = headers["content-length"]?.toLongOrNull() ?: return respond(out, 411, "Length Required")
                if (len < 0 || len > MAX_UPLOAD) return respond(out, 413, "Too Large")
                body = ByteArray(len.toInt())
                var off = 0
                while (off < body.size) {
                    val n = input.read(body, off, body.size - off)
                    if (n < 0) return
                    off += n
                }
            }
            val req = HttpRequest(method, path, query, headers, socket.inetAddress?.hostAddress, body)
            when (val r = resolve(req)) {
                is HttpResponse.Status -> respond(out, r.code, r.text)
                is HttpResponse.Proxy -> proxy(req, r.url, out)
                is HttpResponse.Body -> serve(req, r.source, out)
            }
        } catch (e: Exception) {
            // Players routinely abort range requests when seeking; not an error.
        } finally {
            runCatching { socket.close() }
        }
    }

    private fun serve(req: HttpRequest, src: Source, out: OutputStream) {
        var start = 0L
        var end = src.length - 1
        val range = req.headers["range"]
        val partial = range != null && range.startsWith("bytes=")
        if (partial) {
            val spec = range!!.removePrefix("bytes=").substringBefore(',')
            val a = spec.substringBefore('-')
            val b = spec.substringAfter('-')
            if (a.isEmpty()) {
                start = (src.length - (b.toLongOrNull() ?: 0)).coerceAtLeast(0)
            } else {
                start = a.toLongOrNull() ?: 0
                b.toLongOrNull()?.let { end = minOf(it, src.length - 1) }
            }
            if (start >= src.length || start > end) {
                return respond(out, 416, "Range Not Satisfiable", "Content-Range: bytes */${src.length}\r\n")
            }
        }
        val count = end - start + 1
        val head = buildString {
            append(if (partial) "HTTP/1.1 206 Partial Content\r\n" else "HTTP/1.1 200 OK\r\n")
            append("Content-Type: ${src.mime}\r\n")
            append("Content-Length: $count\r\n")
            append("Accept-Ranges: bytes\r\n")
            append(when (src.cache) {
                CachePolicy.LONG -> "Cache-Control: max-age=86400\r\n"
                CachePolicy.NEVER -> "Cache-Control: no-store\r\n"
                CachePolicy.REVALIDATE -> "Cache-Control: no-cache\r\n" // iOS won't play no-store video
            })
            if (partial) append("Content-Range: bytes $start-$end/${src.length}\r\n")
            append("Connection: close\r\n\r\n")
        }
        out.write(head.toByteArray(Charsets.US_ASCII))
        if (req.method == "HEAD") return out.flush()
        // Browsers (Safari especially) download a whole video as fast as the Wi-Fi allows, which delays
        // everyone's sync messages. Pace them at 3x the video's bitrate after a 20 s head start.
        val pace = if (req.isBrowser && src.avgBytesPerSec > 0) maxOf(src.avgBytesPerSec * 3, 400_000L) else 0L
        src.open(start).use { inp -> copy(inp, out, count, pace) }
        out.flush()
    }

    private fun proxy(req: HttpRequest, url: String, out: OutputStream) {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = req.method
            connectTimeout = 5_000
            readTimeout = 30_000
            req.headers["range"]?.let { setRequestProperty("Range", it) }
            req.headers["user-agent"]?.let { setRequestProperty("User-Agent", it) }
        }
        try {
            val code = conn.responseCode
            val head = buildString {
                append("HTTP/1.1 $code ${conn.responseMessage ?: ""}\r\n")
                for (h in listOf("Content-Type", "Content-Length", "Content-Range", "Accept-Ranges", "Cache-Control")) {
                    conn.getHeaderField(h)?.let { append("$h: $it\r\n") }
                }
                append("Connection: close\r\n\r\n")
            }
            out.write(head.toByteArray(Charsets.US_ASCII))
            if (req.method != "HEAD") (if (code < 400) conn.inputStream else conn.errorStream)?.use { copy(it, out, Long.MAX_VALUE, 0) }
            out.flush()
        } finally {
            conn.disconnect()
        }
    }

    private fun copy(inp: InputStream, out: OutputStream, count: Long, pace: Long) {
        val burst = pace * 20
        val t0 = System.nanoTime()
        val buf = ByteArray(64 * 1024)
        var left = count
        var sent = 0L
        while (left > 0) {
            val n = inp.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
            if (n < 0) break
            out.write(buf, 0, n)
            left -= n
            sent += n
            if (pace > 0 && sent > burst) {
                val aheadMs = (sent - burst) * 1000 / pace - (System.nanoTime() - t0) / 1_000_000
                if (aheadMs > 0) Thread.sleep(aheadMs)
            }
        }
    }

    private fun respond(out: OutputStream, code: Int, text: String, extra: String = "") {
        out.write("HTTP/1.1 $code $text\r\n${extra}Content-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
        out.flush()
    }

    private fun readLine(input: InputStream): String? {
        val sb = StringBuilder()
        while (true) {
            val c = input.read()
            if (c < 0) return if (sb.isEmpty()) null else sb.toString()
            if (c == '\n'.code) return sb.toString().trimEnd('\r')
            sb.append(c.toChar())
            if (sb.length > 8192) return null
        }
    }
}

/** At most [left] bytes of [inner], then end of stream. */
private class Bounded(private val inner: InputStream, private var left: Long) : InputStream() {
    val remaining get() = left
    override fun read(): Int {
        if (left <= 0) return -1
        return inner.read().also { if (it >= 0) left-- }
    }
    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (left <= 0) return -1
        val n = inner.read(b, off, minOf(len.toLong(), left).toInt())
        if (n > 0) left -= n
        return n
    }
    override fun available() = minOf(inner.available().toLong(), left).toInt()
}

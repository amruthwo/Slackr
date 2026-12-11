// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.core.net

import io.github.amruthwo.slackr.core.toHex
import java.io.File
import java.io.InputStream
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread

/**
 * Pull through and cache (SPEC §6.2): a node that passes a video on keeps a copy, so each link carries it once
 * however many people are behind it.
 *
 * The first request for a video starts one download of the whole file into the cache, and every request (any range)
 * reads from that file as it fills: a range-aware tee. A request far beyond what has arrived goes straight upstream
 * instead, so a seek near the end doesn't wait for the whole film. Finished copies are checked against their hash
 * (the SHA-256 the video is named by) and the least recently used go first once the cache passes [maxBytes].
 */
class RelayCache(
    private val dir: File,
    /** The most it keeps; lowering it drops the least recently used straight away. */
    maxBytes: Long,
    private val log: (String) -> Unit = {},
) {
    private class Fill(val file: File, val length: Long, val mime: String) {
        @Volatile var have = 0L
        @Volatile var done = false
        @Volatile var failed = false
        val lock = Object()
    }

    @Volatile var maxBytes: Long = maxBytes
        set(v) { field = v; makeRoom(0) }

    private val fills = ConcurrentHashMap<String, Fill>()
    /** Called with a video's hash once a whole, checked copy is in. */
    @Volatile var onCached: (String) -> Unit = {}

    init { dir.mkdirs(); dir.listFiles()?.filter { it.name.endsWith(PART) }?.forEach { it.delete() } }

    /** The videos held in full. */
    fun holding(): List<String> = dir.listFiles()?.filter { it.isFile && !it.name.endsWith(PART) && !it.name.endsWith(MIME) }?.map { it.name }.orEmpty()

    fun has(hash: String) = safe(hash) && File(dir, hash).isFile

    /** A whole copy in the cache. */
    data class Held(val hash: String, val file: File, val mime: String)

    fun held(): List<Held> = holding().map { h -> Held(h, File(dir, h), File(dir, h + MIME).takeIf { it.isFile }?.readText() ?: "video/mp4") }

    /** Bytes used by whole copies and those still arriving. */
    fun usedBytes(): Long = held().sumOf { it.file.length() } + fills.values.filter { !it.done }.sumOf { it.have }

    /** Drops one copy (it's fetched again if someone needs it). */
    fun drop(hash: String) { if (safe(hash) && fills[hash]?.done != false) { File(dir, hash).delete(); File(dir, hash + MIME).delete(); fills.remove(hash) } }

    /** Empties the cache, except copies still arriving. */
    fun clear() = holding().forEach(::drop)

    /**
     * [hash] from the cache, filling it from [url] (the upstream `/media/` URL with its token) the first time.
     * Null if neither works; then the caller passes the request straight through.
     */
    fun source(hash: String, url: String): Source? {
        if (!safe(hash)) return null
        File(dir, hash).takeIf { it.isFile }?.let { f ->
            f.setLastModified(System.currentTimeMillis())
            val mime = File(dir, hash + MIME).takeIf { it.isFile }?.readText() ?: "video/mp4"
            return Source(f.length(), mime, CachePolicy.REVALIDATE) { off -> f.inputStream().also { it.channel.position(off) } }
        }
        val fill = fills[hash]?.takeIf { !it.failed } ?: start(hash, url) ?: return null
        return Source(fill.length, fill.mime, CachePolicy.REVALIDATE) { off ->
            // Far ahead of the download: straight from upstream, so a seek doesn't wait for everything before it.
            if (!fill.done && off > fill.have + AHEAD) ranged(url, off) else Follow(fill, off)
        }
    }

    @Synchronized
    private fun start(hash: String, url: String): Fill? {
        fills[hash]?.takeIf { !it.failed }?.let { return it }
        val conn = runCatching {
            (URL(url).openConnection() as HttpURLConnection).apply { connectTimeout = 5_000; readTimeout = 30_000 }
                .also { if (it.responseCode != 200) { it.disconnect(); return null } }
        }.getOrElse { return null }
        val length = conn.contentLengthLong
        if (length <= 0) { conn.disconnect(); return null }
        makeRoom(length)
        val mime = conn.contentType ?: "video/mp4"
        val fill = Fill(File(dir, hash + PART), length, mime)
        fills[hash] = fill
        thread(name = "relay-cache", isDaemon = true) {
            val md = MessageDigest.getInstance("SHA-256")
            try {
                RandomAccessFile(fill.file, "rw").use { raf ->
                    conn.inputStream.use { inp ->
                        val buf = ByteArray(256 * 1024)
                        while (fill.have < length) {
                            val n = inp.read(buf); if (n < 0) break
                            raf.write(buf, 0, n)
                            md.update(buf, 0, n)
                            synchronized(fill.lock) { fill.have += n; fill.lock.notifyAll() }
                        }
                    }
                }
                val hex = md.digest().toHex()
                if (fill.have != length || (HEX.matches(hash) && hex != hash)) throw IllegalStateException("copy of $hash didn't check out")
                File(dir, hash + MIME).writeText(mime)
                fill.file.renameTo(File(dir, hash))
                synchronized(fill.lock) { fill.done = true; fill.lock.notifyAll() }
                log("cached $hash (${length / 1_000_000} MB)")
                runCatching { onCached(hash) }
            } catch (e: Exception) {
                log("caching $hash: $e")
                synchronized(fill.lock) { fill.failed = true; fill.lock.notifyAll() }
                fill.file.delete()
            } finally {
                conn.disconnect()
                fills.remove(hash, fill)
            }
        }
        return fill
    }

    /** Reads the filling file from [pos], waiting for bytes as they arrive (then from the finished copy). */
    private inner class Follow(private val fill: Fill, private var pos: Long) : InputStream() {
        private var raf: RandomAccessFile? = null
        override fun read(): Int { val b = ByteArray(1); return if (read(b, 0, 1) < 0) -1 else b[0].toInt() and 0xff }
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (pos >= fill.length) return -1
            synchronized(fill.lock) {
                val until = System.currentTimeMillis() + 30_000
                while (fill.have <= pos && !fill.done && !fill.failed) {
                    val wait = until - System.currentTimeMillis()
                    if (wait <= 0) throw java.io.IOException("upstream stalled")
                    fill.lock.wait(wait)
                }
                if (fill.failed && fill.have <= pos) throw java.io.IOException("upstream failed")
            }
            val r = raf ?: RandomAccessFile(fill.file.takeIf { it.exists() } ?: File(fill.file.parentFile, fill.file.name.removeSuffix(PART)), "r").also { raf = it }
            r.seek(pos)
            val n = r.read(b, off, minOf(len.toLong(), (if (fill.done) fill.length else fill.have) - pos).toInt())
            if (n > 0) pos += n
            return n
        }
        override fun close() { raf?.close() }
    }

    private fun ranged(url: String, off: Long): InputStream {
        val c = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 5_000; readTimeout = 30_000
            setRequestProperty("Range", "bytes=$off-")
        }
        if (c.responseCode != 206) { c.disconnect(); throw java.io.IOException("upstream can't seek") }
        return c.inputStream
    }

    /** Drops the least recently used copies until [incoming] more bytes fit. */
    @Synchronized private fun makeRoom(incoming: Long) {
        val files = dir.listFiles()?.filter { it.isFile && !it.name.endsWith(PART) && !it.name.endsWith(MIME) }.orEmpty().sortedBy { it.lastModified() }
        var used = files.sumOf { it.length() } + fills.values.sumOf { it.length }
        for (f in files) {
            if (used + incoming <= maxBytes) break
            used -= f.length()
            f.delete(); File(dir, f.name + MIME).delete()
        }
    }

    private fun safe(hash: String) = hash.isNotEmpty() && hash.all { it.isLetterOrDigit() || it == '-' }

    companion object {
        private const val PART = ".part"
        private const val MIME = ".type"
        /** How far past the download a request may start and still wait for it (else it goes straight upstream). */
        const val AHEAD = 16L shl 20
        private val HEX = Regex("[0-9a-f]{64}")
        const val DEFAULT_BYTES = 2L shl 30
    }
}

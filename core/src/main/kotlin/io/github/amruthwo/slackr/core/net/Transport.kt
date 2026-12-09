// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.core.net

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.net.Socket
import java.security.MessageDigest
import java.util.Base64

/** A two-way stream of JSON messages: length-prefixed frames (Android peers) or a WebSocket (browsers). */
interface Transport {
    val remoteAddress: String?
    /** The next message, or null when the other side closed. */
    fun receive(): String?
    fun send(text: String)
    fun close()
}

/** SPEC §13.1: each frame is `u32 length | bytes`, big-endian. Plaintext JSON until Phase 3 seals it. */
class FrameTransport(private val socket: Socket) : Transport {
    private val input = DataInputStream(socket.getInputStream().buffered())
    private val output = DataOutputStream(socket.getOutputStream().buffered())
    override val remoteAddress: String? = socket.inetAddress?.hostAddress

    override fun receive(): String? {
        val len = try { input.readInt() } catch (e: EOFException) { return null }
        if (len < 0 || len > MAX_FRAME) throw IllegalStateException("frame of $len bytes")
        val bytes = ByteArray(len)
        input.readFully(bytes)
        return String(bytes, Charsets.UTF_8)
    }

    override fun send(text: String) {
        val bytes = text.toByteArray(Charsets.UTF_8)
        synchronized(output) {
            output.writeInt(bytes.size)
            output.write(bytes)
            output.flush()
        }
    }

    override fun close() { runCatching { socket.close() } }

    companion object {
        const val MAX_FRAME = 4 shl 20
    }
}

/** Minimal RFC 6455 WebSocket, server side, text frames (from RTH). */
class WebSocketTransport(private val socket: Socket, private val input: InputStream) : Transport {
    private val out: OutputStream = socket.getOutputStream()
    override val remoteAddress: String? = socket.inetAddress?.hostAddress

    override fun receive(): String? {
        val message = ByteArrayOutputStream()
        while (true) {
            val b0 = input.read()
            if (b0 < 0) return null
            val b1 = readByte()
            val fin = b0 and 0x80 != 0
            val opcode = b0 and 0x0f
            var len = (b1 and 0x7f).toLong()
            if (len == 126L) len = ((readByte() shl 8) or readByte()).toLong()
            else if (len == 127L) { len = 0; repeat(8) { len = (len shl 8) or readByte().toLong() } }
            if (len > FrameTransport.MAX_FRAME) return null
            val mask = if (b1 and 0x80 != 0) ByteArray(4) { readByte().toByte() } else null
            val payload = ByteArray(len.toInt())
            var off = 0
            while (off < payload.size) {
                val n = input.read(payload, off, payload.size - off)
                if (n < 0) throw EOFException()
                off += n
            }
            if (mask != null) for (i in payload.indices) payload[i] = (payload[i].toInt() xor mask[i % 4].toInt()).toByte()
            when (opcode) {
                0x8 -> { runCatching { frame(0x8, ByteArray(0)) }; return null }
                0x9 -> frame(0xA, payload)
                0xA -> {}
                0x0, 0x1, 0x2 -> {
                    message.write(payload)
                    if (fin) return message.toString("UTF-8")
                }
            }
        }
    }

    private fun readByte(): Int {
        val b = input.read()
        if (b < 0) throw EOFException()
        return b
    }

    override fun send(text: String) = frame(0x1, text.toByteArray(Charsets.UTF_8))

    private fun frame(opcode: Int, payload: ByteArray) = synchronized(out) {
        out.write(0x80 or opcode)
        when {
            payload.size < 126 -> out.write(payload.size)
            payload.size < 65536 -> { out.write(126); out.write(payload.size shr 8); out.write(payload.size and 0xff) }
            else -> { out.write(127); for (i in 7 downTo 0) out.write(((payload.size.toLong() shr (8 * i)) and 0xff).toInt()) }
        }
        out.write(payload)
        out.flush()
    }

    override fun close() { runCatching { socket.close() } }

    companion object {
        fun acceptKey(key: String): String = Base64.getEncoder().encodeToString(
            MessageDigest.getInstance("SHA-1").digest((key.trim() + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray()),
        )
    }
}

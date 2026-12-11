// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** A moment in a video, attached to a chat message by typing `@1:23`. */
@Serializable
data class VideoRef(val itemId: String, val positionMs: Long, val title: String = "")

/** A picture or GIF in a message: kept by the host, served at `/img/<hash>?a=<token>`. */
@Serializable
data class ChatImage(val hash: String, val type: String, val width: Int = 0, val height: Int = 0, val bytes: Long = 0)

/**
 * A browser asking the party to download a link for it (browsers can't): shown in chat as a card. Any phone that can
 * download takes it on with Accept; the host or a moderator can decline it, and whoever asked can cancel it.
 */
@Serializable
data class LinkAsk(
    val url: String,
    /** "LOW", "SD", "HD", "BEST" or "SOUND". */
    val quality: String = "HD",
    /** The browser it's for (the item is theirs once it's added). */
    val forNodeId: String,
    val title: String = "",
    val durationMs: Long = 0,
    /** A picture of it on the web, if the phone that posted it could find one. */
    val thumb: String = "",
    val state: String = OPEN,
    val takenBy: String = "",
    val takenName: String = "",
    /** 0..100 while downloading, -1 when not known. */
    val percent: Float = -1f,
    val error: String? = null,
) {
    val active get() = state == OPEN || state == TAKEN

    companion object {
        const val OPEN = "open"
        const val TAKEN = "taken"
        const val DONE = "done"
        const val FAILED = "failed"
        const val DECLINED = "declined"
    }
}

/** The phone a browser joined through → host: post [ask] in chat for that browser. */
@Serializable @SerialName("askPost")
data class AskPost(val msgId: String, val ask: LinkAsk) : Msg

/**
 * Node → host, about a [LinkAsk]: [action] "take" (I'll download it), "decline" (host or moderator), "cancel" (whoever
 * asked), or from the phone that took it: "progress", "done" or "failed".
 */
@Serializable @SerialName("askAnswer")
data class AskAnswer(val msgId: String, val action: String, val percent: Float = -1f, val error: String? = null) : Msg

/**
 * A group chat message. A node sends one with only [msgId], [text] and maybe [replyTo]/[videoRef]; the host fills
 * in who sent it and when, numbers it, and sends it to everyone. The same [msgId] again replaces it (reactions,
 * deletion), so a message is always shown in its latest form.
 */
@Serializable @SerialName("chat")
data class ChatMsg(
    val msgId: String,
    val text: String = "",
    val author: String = "",
    val authorName: String = "",
    /** The host's wall clock, ms. */
    val sentAtMs: Long = 0,
    /** Order in the room, from the host. */
    val seq: Long = 0,
    val replyTo: String? = null,
    val videoRef: VideoRef? = null,
    val image: ChatImage? = null,
    /** Emoji → node ids that reacted with it. */
    val reactions: Map<String, List<String>> = emptyMap(),
    val deleted: Boolean = false,
    /** A note from the party itself ("Ana muted Ben for 5 minutes"), shown as a quiet line. */
    val system: Boolean = false,
    /** A browser's download request (see [LinkAsk]). */
    val ask: LinkAsk? = null,
) : Msg

/** Host → a joiner: the recent messages, oldest first. */
@Serializable @SerialName("chatHistory")
data class ChatHistory(val messages: List<ChatMsg> = emptyList()) : Msg

/** Node → host: toggle a reaction on a message. */
@Serializable @SerialName("react")
data class React(val msgId: String, val emoji: String) : Msg

/** Node → host: delete a message (its author or the host only). */
@Serializable @SerialName("chatDelete")
data class ChatDelete(val msgId: String) : Msg

/** Someone is typing: node → host (no [nodeId]), then host → everyone else. At most every 3 s. */
@Serializable @SerialName("typing")
data class Typing(val nodeId: String = "") : Msg

/** A live reaction floating over everyone's video. */
@Serializable @SerialName("burst")
data class Burst(val emoji: String, val nodeId: String = "") : Msg

object Chat {
    const val MAX_TEXT = 2000
    const val HISTORY = 500
    /** Quick reactions, for messages and over the video. */
    val QUICK = listOf("😂", "❤️", "👍", "😮", "😢", "🔥")

    private val stamp = Regex("""(?<![\w@])@((\d{1,2}):)?(\d{1,2}):(\d{2})\b""")

    /** The first `@m:ss` or `@h:mm:ss` in [text], in ms. */
    fun timestampMs(text: String): Long? = stamp.find(text)?.let { m ->
        val h = m.groupValues[2].toLongOrNull() ?: 0
        val mm = m.groupValues[3].toLong()
        val ss = m.groupValues[4].toLong()
        if (ss >= 60 || (m.groupValues[2].isNotEmpty() && mm >= 60)) null else ((h * 60 + mm) * 60 + ss) * 1000
    }

    /** Is [text] talking to [name]? `@Spicy` or `@Spicy Walrus` (first word is enough), case ignored. */
    fun mentions(text: String, name: String): Boolean {
        val first = name.substringBefore(' ').trim()
        if (first.isEmpty()) return false
        return Regex("""@${Regex.escape(first)}(?![\w])""", RegexOption.IGNORE_CASE).containsMatchIn(text)
    }

    fun format(ms: Long): String {
        val t = ms / 1000
        val h = t / 3600; val m = t % 3600 / 60; val s = t % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }
}

/** The group room as the host keeps it: the last [Chat.HISTORY] messages, in order. */
class ChatRoom(
    private val nowMs: () -> Long = System::currentTimeMillis,
    /** Pictures must already be uploaded to the host. */
    private val images: ImageStore? = null,
) {
    private val messages = LinkedHashMap<String, ChatMsg>()
    private var seq = 0L

    @Synchronized fun history(): List<ChatMsg> = messages.values.toList()

    /** A reopened room's messages. Pictures aren't kept between sessions, so those say so instead. */
    @Synchronized fun restore(saved: List<ChatMsg>) {
        messages.clear()
        saved.takeLast(Chat.HISTORY).forEach { m ->
            var r = if (m.image == null) m else m.copy(image = null, text = m.text.ifEmpty { "📷 (a picture from last time)" })
            // Nobody is downloading it any more.
            if (r.ask?.active == true) r = r.copy(ask = r.ask!!.copy(state = LinkAsk.FAILED, error = "Asked last time", percent = -1f))
            messages[m.msgId] = r
        }
        seq = saved.maxOfOrNull { it.seq } ?: 0
    }

    /** A new message from [author]: stamped, numbered and kept. Null if it's empty or a repeat. */
    @Synchronized fun post(msg: ChatMsg, author: Profile): ChatMsg? {
        val text = msg.text.trim().take(Chat.MAX_TEXT)
        val image = msg.image?.let { images?.info(it.hash)?.copy(width = it.width.coerceIn(0, 20_000), height = it.height.coerceIn(0, 20_000)) }
        if ((text.isEmpty() && image == null) || msg.msgId.isBlank() || msg.msgId.length > 64 || messages.containsKey(msg.msgId)) return null
        val stamped = ChatMsg(
            msgId = msg.msgId, text = text, author = author.nodeId, authorName = author.name, sentAtMs = nowMs(),
            seq = ++seq, replyTo = msg.replyTo?.takeIf { messages.containsKey(it) },
            videoRef = msg.videoRef?.let { it.copy(title = it.title.take(200)) }, image = image,
        )
        messages[stamped.msgId] = stamped
        while (messages.size > Chat.HISTORY) messages.remove(messages.keys.first())
        return stamped
    }

    /** A browser's download request, posted for [author] (the browser) by the phone it joined through. */
    @Synchronized fun postAsk(msgId: String, ask: LinkAsk, author: Profile): ChatMsg? {
        if (msgId.isBlank() || msgId.length > 64 || messages.containsKey(msgId)) return null
        if (!ask.url.startsWith("http://") && !ask.url.startsWith("https://")) return null
        val clean = LinkAsk(
            url = ask.url.take(2000), quality = ask.quality.take(8), forNodeId = author.nodeId, title = ask.title.trim().take(200),
            durationMs = ask.durationMs.coerceIn(0, 100L * 3600_000),
            thumb = ask.thumb.takeIf { it.startsWith("https://") || it.startsWith("http://") }?.take(2000).orEmpty(),
        )
        val m = ChatMsg(msgId = msgId, author = author.nodeId, authorName = author.name, sentAtMs = nowMs(), seq = ++seq, ask = clean)
        messages[msgId] = m
        while (messages.size > Chat.HISTORY) messages.remove(messages.keys.first())
        return m
    }

    @Synchronized fun find(msgId: String): ChatMsg? = messages[msgId]

    /**
     * [by] answers a request (see [AskAnswer]). [canDecline]: the host or a moderator. Returns the updated message,
     * or null if that answer isn't theirs to give (or changes nothing).
     */
    @Synchronized fun answerAsk(msgId: String, by: Profile, action: String, percent: Float, error: String?, canDecline: Boolean,
                                /** [by] is the phone the asking browser joined through (it cancels for it). */
                                forAsker: Boolean = false): ChatMsg? {
        val m = messages[msgId]?.takeIf { !it.deleted } ?: return null
        val a = m.ask ?: return null
        val mine = a.takenBy == by.nodeId && a.state == LinkAsk.TAKEN
        val next = when (action) {
            "take" -> if (a.state == LinkAsk.OPEN && !by.isWeb) a.copy(state = LinkAsk.TAKEN, takenBy = by.nodeId, takenName = by.name, percent = -1f) else null
            "decline" -> if (a.active && canDecline) a.copy(state = LinkAsk.DECLINED, error = "Declined by ${by.name}") else null
            "cancel" -> if (a.active && (by.nodeId == a.forNodeId || forAsker)) a.copy(state = LinkAsk.DECLINED, error = "Cancelled") else null
            "progress" -> if (mine) a.copy(percent = percent.coerceIn(0f, 100f)) else null
            "done" -> if (mine) a.copy(state = LinkAsk.DONE, percent = 100f) else null
            "failed" -> if (mine) a.copy(state = LinkAsk.FAILED, error = error?.take(200) ?: "Couldn't download it") else null
            else -> null
        } ?: return null
        val updated = m.copy(ask = next)
        messages[msgId] = updated
        return updated
    }

    /** [nodeId] left with requests unfinished: back to open, for someone else to take. */
    @Synchronized fun reopenAsks(nodeId: String): List<ChatMsg> = messages.values.filter { it.ask?.state == LinkAsk.TAKEN && it.ask.takenBy == nodeId }.map { m ->
        m.copy(ask = m.ask!!.copy(state = LinkAsk.OPEN, takenBy = "", takenName = "", percent = -1f)).also { messages[m.msgId] = it }
    }

    /** [phone] is downloading (or has downloaded) a request for browser [forNodeId], so it may add the result for them. */
    @Synchronized fun tookFor(phone: String, forNodeId: String) = messages.values.any {
        it.ask?.let { a -> a.takenBy == phone && a.forNodeId == forNodeId && (a.state == LinkAsk.TAKEN || a.state == LinkAsk.DONE) } == true
    }

    /** A quiet line from the party itself, such as a moderation note. */
    @Synchronized fun note(text: String): ChatMsg {
        val m = ChatMsg(msgId = "sys-" + java.util.UUID.randomUUID().toString().take(12), text = text.take(Chat.MAX_TEXT),
            sentAtMs = nowMs(), seq = ++seq, system = true)
        messages[m.msgId] = m
        while (messages.size > Chat.HISTORY) messages.remove(messages.keys.first())
        return m
    }

    /** Toggles [nodeId]'s [emoji] on a message; returns the updated message. */
    @Synchronized fun react(msgId: String, emoji: String, nodeId: String): ChatMsg? {
        val m = messages[msgId]?.takeIf { !it.deleted } ?: return null
        if (emoji.isBlank() || emoji.length > 16) return null
        val who = m.reactions[emoji].orEmpty()
        val now = if (nodeId in who) who - nodeId else who + nodeId
        val updated = m.copy(reactions = (m.reactions - emoji).let { if (now.isEmpty()) it else it + (emoji to now) })
        messages[msgId] = updated
        return updated
    }

    /** Deletes a message if [nodeId] wrote it or [isHost]; it stays as a "deleted" placeholder. */
    @Synchronized fun delete(msgId: String, nodeId: String, isHost: Boolean): ChatMsg? {
        val m = messages[msgId] ?: return null
        if (m.deleted || (m.author != nodeId && !isHost)) return null
        val updated = m.copy(text = "", deleted = true, reactions = emptyMap(), videoRef = null, image = null, ask = null)
        messages[msgId] = updated
        return updated
    }
}

/** A node's copy of the room: merges what the host sends, by msgId, kept in the host's order. */
class ChatMirror {
    private val messages = LinkedHashMap<String, ChatMsg>()

    @Synchronized fun reset(history: List<ChatMsg>): List<ChatMsg> {
        messages.clear()
        history.forEach { messages[it.msgId] = it }
        return list()
    }

    @Synchronized fun apply(m: ChatMsg): List<ChatMsg> {
        messages[m.msgId] = m
        while (messages.size > Chat.HISTORY) messages.remove(messages.keys.first())
        return list()
    }

    private fun list() = messages.values.sortedBy { it.seq }
}

/**
 * The party's chat pictures, on the host, in memory: up to [maxBytes] in all, oldest dropped first. Only real
 * JPEG, PNG, GIF and WebP files are kept (checked by their first bytes, not by what the sender says).
 */
class ImageStore(private val maxBytes: Long = 96L shl 20) {
    private val images = LinkedHashMap<String, Pair<ChatImage, ByteArray>>()
    private var total = 0L

    /** Stores [bytes]; returns its info, or null if it isn't a picture this accepts. */
    @Synchronized fun put(bytes: ByteArray): ChatImage? {
        val type = sniff(bytes) ?: return null
        if (bytes.size > io.github.amruthwo.slackr.core.net.MAX_UPLOAD) return null
        val hash = java.security.MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }.take(40)
        images[hash]?.let { return it.first }
        val info = ChatImage(hash, type, bytes = bytes.size.toLong())
        images[hash] = info to bytes
        total += bytes.size
        while (total > maxBytes && images.size > 1) {
            val oldest = images.keys.first()
            total -= images.remove(oldest)!!.second.size
        }
        return info
    }

    @Synchronized fun info(hash: String): ChatImage? = images[hash]?.first
    @Synchronized fun get(hash: String): Pair<ChatImage, ByteArray>? = images[hash]

    companion object {
        fun sniff(b: ByteArray): String? {
            fun at(i: Int, vararg v: Int) = b.size >= i + v.size && v.indices.all { (b[i + it].toInt() and 0xff) == v[it] }
            return when {
                at(0, 0xFF, 0xD8, 0xFF) -> "image/jpeg"
                at(0, 0x89, 0x50, 0x4E, 0x47) -> "image/png"
                at(0, 0x47, 0x49, 0x46, 0x38) -> "image/gif"
                at(0, 0x52, 0x49, 0x46, 0x46) && at(8, 0x57, 0x45, 0x42, 0x50) -> "image/webp"
                else -> null
            }
        }
    }
}

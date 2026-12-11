// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.core.demo

import io.github.amruthwo.slackr.core.Cmd
import io.github.amruthwo.slackr.core.CmdAction
import io.github.amruthwo.slackr.core.Contributor
import io.github.amruthwo.slackr.core.Item
import io.github.amruthwo.slackr.core.Mesh
import io.github.amruthwo.slackr.core.Names
import io.github.amruthwo.slackr.core.NodeKeys
import io.github.amruthwo.slackr.core.PeerBuild
import io.github.amruthwo.slackr.core.Profile
import io.github.amruthwo.slackr.core.ProfileColor
import io.github.amruthwo.slackr.core.net.CachePolicy
import io.github.amruthwo.slackr.core.net.Source
import io.github.amruthwo.slackr.core.Invite
import io.github.amruthwo.slackr.core.party.NodePorts
import io.github.amruthwo.slackr.core.party.PartyHost
import io.github.amruthwo.slackr.core.party.Platform
import io.github.amruthwo.slackr.core.party.WebAdds
import io.github.amruthwo.slackr.core.party.WebJob
import java.io.InputStream
import io.github.amruthwo.slackr.core.sha256
import io.github.amruthwo.slackr.core.toHex
import java.io.File
import java.io.FileInputStream
import java.util.UUID

/**
 * A headless host on a computer: the same PartyHost the phone runs, with demo videos, for testing the web
 * client in a browser (and for screenshots). Run with `./gradlew :core:demoHost` (see tools/webtest).
 * Arguments: <media dir> <web dir>... ; prints the join link and everyone's sync numbers.
 */
private fun mimeOf(f: File) = when (f.extension) {
    "mkv" -> "video/x-matroska"; "m4a" -> "audio/mp4"; "mp3" -> "audio/mpeg"; else -> "video/mp4"
}

private lateinit var hostAdds: DemoAdds

/**
 * Stands in for a phone taking files and links from browsers (BrowserAdds on Android): uploads are kept in a temp
 * folder; a "download" copies the first demo video over 3 s (a link with "fail" in it fails, as a private video would).
 */
private class DemoAdds(
    private val party: io.github.amruthwo.slackr.core.party.Party,
    private val files: MutableMap<String, File>,
    private val mediaDir: File,
    private val itemFor: (File) -> Item,
) : WebAdds {
    private val jobs = java.util.concurrent.ConcurrentHashMap<String, Pair<String, WebJob>>()
    private val dir = kotlin.io.path.createTempDirectory("demo-adds").toFile().apply { deleteOnExit() }
    override val links = true

    private fun add(by: String, f: File, title: String) {
        val item = itemFor(f).let { it.copy(title = title.ifBlank { it.title }) }
        files[item.contentHash] = f
        party.contribute(item, forNodeId = by)
    }

    override fun upload(by: String, name: String, mime: String, length: Long, input: InputStream): WebJob {
        val f = File(dir, "${UUID.randomUUID()}-${name}")
        val n = f.outputStream().use { out -> input.copyTo(out) }
        check(n == length) { "The upload stopped part way" }
        add(by, f, name.substringBeforeLast('.'))
        return WebJob("add-${UUID.randomUUID()}", name.substringBeforeLast('.'), "add", state = "done").also { jobs[it.id] = by to it }
    }

    /**
     * As on the phone: the link becomes a request card in chat; here the host takes it on after a moment (a link with
     * "nobody" in it stays waiting), downloads for 3 s and adds the result for the browser ("fail": fails).
     */
    override fun link(by: String, url: String, quality: String): WebJob {
        val id = io.github.amruthwo.slackr.core.party.newMsgId()
        val title = "Downloaded from " + (runCatching { java.net.URI(url).host }.getOrNull() ?: "a link")
        asks[id] = by
        party.postAsk(id, io.github.amruthwo.slackr.core.LinkAsk(url, quality, forNodeId = by, title = title, durationMs = 95_000))
        kotlin.concurrent.thread(isDaemon = true) {
            Thread.sleep(1_500)
            if ("nobody" in url || ask(id)?.state != io.github.amruthwo.slackr.core.LinkAsk.OPEN) return@thread
            party.answerAsk(io.github.amruthwo.slackr.core.AskAnswer(id, "take"))
            for (p in 0..100 step 10) {
                Thread.sleep(300)
                if (ask(id)?.state != io.github.amruthwo.slackr.core.LinkAsk.TAKEN) return@thread
                party.answerAsk(io.github.amruthwo.slackr.core.AskAnswer(id, "progress", percent = p.toFloat()))
            }
            if ("fail" in url) { party.answerAsk(io.github.amruthwo.slackr.core.AskAnswer(id, "failed", error = "This video is private.")); return@thread }
            val src = mediaDir.listFiles()!!.filter { it.extension == "mp4" }.minBy { it.name }
            val f = File(dir, "$id.mp4").also { src.copyTo(it) }
            add(by, f, title)
            party.answerAsk(io.github.amruthwo.slackr.core.AskAnswer(id, "done"))
        }
        return view(id, by)!!
    }

    private val asks = java.util.concurrent.ConcurrentHashMap<String, String>()
    private fun ask(id: String) = party.chat.value.firstOrNull { it.msgId == id }?.ask
    private fun view(id: String, by: String): WebJob? {
        if (asks[id] != by) return null
        val a = ask(id) ?: return WebJob(id, "a link", "ask")
        val L = io.github.amruthwo.slackr.core.LinkAsk
        return when (a.state) {
            L.OPEN -> WebJob(id, a.title, "ask")
            L.TAKEN -> WebJob(id, a.title, "download", a.percent)
            L.DONE -> WebJob(id, a.title, "download", state = "done")
            else -> WebJob(id, a.title, "download", state = "failed", error = a.error)
        }
    }

    override fun jobs(by: String) = jobs.values.filter { it.first == by }.map { it.second }.sortedBy { it.id } + asks.keys.mapNotNull { view(it, by) }
    override fun cancel(by: String, id: String) {
        if (asks[id] == by) { party.answerAsk(io.github.amruthwo.slackr.core.AskAnswer(id, "cancel")); return }
        jobs[id]?.takeIf { it.first == by && it.second.state == "running" }?.let { jobs[id] = by to it.second.copy(state = "failed", error = "Cancelled") }
    }
}

fun main(args: Array<String>) {
    val mediaDir = File(args.getOrElse(0) { "build/demo-media" })
    val webDirs = args.drop(1).map(::File)
    val files = mutableMapOf<String, File>()
    val thumbs = mutableMapOf<String, ByteArray>()
    val platform = object : Platform {
        override fun nowNs() = System.nanoTime()
        override fun localMedia(contentHash: String) = files[contentHash]?.let { f ->
            val mime = mimeOf(f)
            Source(f.length(), mime, CachePolicy.REVALIDATE, avgBytesPerSec = 400_000) { off -> FileInputStream(f).also { it.channel.position(off) } }
        }
        override fun thumbnail(contentHash: String) = thumbs[contentHash]?.let { Source.bytes(it, "image/jpeg", CachePolicy.LONG) }
        override fun webAsset(path: String): Source? {
            for (d in webDirs) {
                val f = File(d, path)
                if (f.isFile) return Source(f.length(), "", open = { off -> FileInputStream(f).also { it.channel.position(off) } })
            }
            return null
        }
        override val build = PeerBuild("demo", "0.2.0", 2, "full")
        override fun log(text: String) = println("[log] $text")
        override val webAdds: WebAdds get() = hostAdds
    }

    val me = Profile(NodeKeys.generate().nodeId, "Spicy Walrus", "🦭", ProfileColor.GREEN)
    val mesh = Mesh.create("Friday Films", me.nodeId, System.currentTimeMillis())
    val host = PartyHost(platform, me, mesh, NodePorts(), announce = false, watching = false)
    host.start()

    /** Hashes, probes and thumbnails [f], ready to add. */
    fun itemFor(f: File, c: Contributor): Item {
        val hash = f.inputStream().use { inp -> java.security.MessageDigest.getInstance("SHA-256").let { md ->
            val buf = ByteArray(1 shl 20); while (true) { val n = inp.read(buf); if (n < 0) break; md.update(buf, 0, n) }; md.digest().toHex() } }
        files[hash] = f
        val probe = ProcessBuilder("ffprobe", "-v", "error", "-show_entries", "format=duration:format_tags=title,artist,album:stream=codec_type,codec_name,width,height",
            "-of", "default=nw=1", f.path).redirectErrorStream(true).start().inputStream.bufferedReader().readText()
        fun field(name: String) = Regex("^$name=(.*)$", RegexOption.MULTILINE).findAll(probe).map { it.groupValues[1] }.toList()
        // Streams by type: a song's cover art shows up as a "video" stream, but it's music.
        val streams = Regex("codec_name=(\\S*)\\s+codec_type=(\\S*)").findAll(probe).map { it.groupValues[2] to it.groupValues[1] }.toList()
        val isAudio = f.extension in setOf("m4a", "mp3")
        val videoName = if (isAudio) null else streams.firstOrNull { it.first == "video" }?.second
        val audioName = streams.firstOrNull { it.first == "audio" }?.second
        val video = mapOf("h264" to "video/avc", "vp9" to "video/x-vnd.on2.vp9")[videoName] ?: videoName.orEmpty()
        val audio = mapOf("aac" to "audio/mp4a-latm", "opus" to "audio/opus", "mp3" to "audio/mpeg")[audioName] ?: audioName.orEmpty()
        val thumb = File.createTempFile("thumb", ".jpg")
        if (isAudio) ProcessBuilder("ffmpeg", "-loglevel", "error", "-y", "-i", f.path, "-an", "-frames:v", "1", "-vf", "scale=512:-1", thumb.path).start().waitFor()
        else ProcessBuilder("ffmpeg", "-loglevel", "error", "-y", "-ss", "3", "-i", f.path, "-frames:v", "1", "-vf", "scale=320:-1", thumb.path).start().waitFor()
        if (thumb.length() > 0) thumbs[hash] = thumb.readBytes()
        fun tag(name: String) = field("TAG:$name").firstOrNull().orEmpty()
        return Item(UUID.randomUUID().toString(), hash, tag("title").ifEmpty { f.nameWithoutExtension },
            ((field("duration").firstOrNull()?.toDoubleOrNull() ?: 0.0) * 1000).toLong(), f.length(),
            if (isAudio) 0 else field("width").firstOrNull()?.toIntOrNull() ?: 0, if (isAudio) 0 else field("height").firstOrNull()?.toIntOrNull() ?: 0,
            video, audio, mimeOf(f), c, artist = tag("artist"), album = tag("album"))
    }

    hostAdds = DemoAdds(host, files, mediaDir) { f -> itemFor(f, Contributor(me.nodeId, me.name)) }
    // Pretend two other phones are here with their own videos (the demo host serves them all).
    val contributors = listOf(Contributor(me.nodeId, me.name), Contributor("demo-mint-okapi", "Mint Okapi"))
    for ((i, f) in mediaDir.listFiles()!!.filter { it.extension in setOf("mp4", "mkv", "m4a", "mp3") }.sortedBy { it.name }.withIndex())
        host.command(Cmd(CmdAction.ADD, item = itemFor(f, contributors[i % contributors.size])))
    val invite = Invite(mesh.meshId, mesh.meshKey, mesh.name, host = "127.0.0.1")
    println("JOIN ${invite.webUrl()}")
    // And a bridge (a joined phone others join through), whose clock is 2.5 s off, on ports 47651/47652.
    // (It serves only what browsers on it uploaded.)
    val bridgeFiles = java.util.concurrent.ConcurrentHashMap<String, File>()
    lateinit var bridgeAdds: DemoAdds
    val bridgePlatform = object : Platform by platform {
        override fun nowNs() = System.nanoTime() + 2_500_000_000L
        override fun localMedia(contentHash: String): Source? = bridgeFiles[contentHash]?.let { f ->
            Source(f.length(), mimeOf(f), CachePolicy.REVALIDATE) { off -> FileInputStream(f).also { it.channel.position(off) } }
        }
        override fun thumbnail(contentHash: String): Source? = thumbs[contentHash]?.takeIf { bridgeFiles.containsKey(contentHash) }?.let { Source.bytes(it, "image/jpeg", CachePolicy.LONG) }
        override val webAdds: WebAdds get() = bridgeAdds
    }
    val bridge = io.github.amruthwo.slackr.core.party.PartyClient(bridgePlatform,
        Profile(NodeKeys.generate().nodeId, "Mint Okapi", "🦦", ProfileColor.BLUE), "127.0.0.1",
        myPorts = NodePorts(47651, 47652), meshId = mesh.meshId, meshKey = mesh.meshKey, bridge = true)
    bridgeAdds = DemoAdds(bridge, bridgeFiles, mediaDir) { f -> itemFor(f, Contributor("", "")) }
    bridge.start()
    println("BRIDGE http://127.0.0.1:47652/#m=${java.net.URLEncoder.encode(mesh.meshId, "UTF-8")}&k=${java.net.URLEncoder.encode(mesh.meshKey, "UTF-8").replace("+", "%20")}")
    println("names: ${Names.random().name}")
    // For tests: moderation requests as the host, one JSON ModCmd per line appended to build/demo-cmds.txt.
    val cmds = java.io.File("build/demo-cmds.txt").apply { parentFile.mkdirs(); writeText("") }
    println("CMDS ${cmds.absolutePath}")
    kotlin.concurrent.thread(isDaemon = true) {
        var done = 0
        while (true) {
            Thread.sleep(200)
            val lines = runCatching { cmds.readLines() }.getOrDefault(emptyList())
            lines.drop(done).filter { it.isNotBlank() }.forEach { line ->
                // A line with "g": 1 is a game move as the host; anything else a moderation request.
                runCatching {
                    // {"lobby":"admit"} or {"lobby":"deny"}: answers everyone asking to join.
                    if (line.contains("\"lobby\"")) host.lobby.value.forEach { host.answer(it.id, line.contains("admit")) }
                    // A party game move: {"t":"playCmd",…} or {"t":"ink",…}, as the host, or as Mint Okapi with "by":"okapi".
                    else if (line.contains("\"t\":\"playCmd\"") || line.contains("\"t\":\"ink\"")) {
                        val okapi = line.contains("\"by\":\"okapi\"")
                        when (val m = io.github.amruthwo.slackr.core.Wire.decode(line.replace("\"by\":\"okapi\"", "\"by\":\"\""))) {
                            is io.github.amruthwo.slackr.core.PlayCmd -> if (okapi) bridge.playCmd(m) else host.playCmd(m)
                            is io.github.amruthwo.slackr.core.Ink -> if (okapi) bridge.draw(m) else host.draw(m)
                            else -> println("bad command: $line")
                        }
                    }
                    else if (line.contains("\"g\":1") || line.contains("\"g\": 1"))
                        host.gameCmd(io.github.amruthwo.slackr.core.Wire.json.decodeFromString(io.github.amruthwo.slackr.core.GameCmd.serializer(), line))
                    else host.moderate(io.github.amruthwo.slackr.core.Wire.json.decodeFromString(io.github.amruthwo.slackr.core.ModCmd.serializer(), line))
                }
                    .onFailure { println("bad command: $line ($it)") }
            }
            done = lines.size
        }
    }
    // For tests: what the host and Mint Okapi can see that others can't (their cards, role or word), one JSON per line.
    val secretsFile = java.io.File("build/demo-secrets.txt").apply { writeText("") }
    fun writeSecrets() = secretsFile.writeText(listOf("host" to host.secret.value, "okapi" to bridge.secret.value).joinToString("") { (who, s) ->
        "$who\t${s?.let { io.github.amruthwo.slackr.core.Wire.encode(it) } ?: "null"}\n" })
    kotlin.concurrent.thread(isDaemon = true) { kotlinx.coroutines.runBlocking { host.secret.collect { writeSecrets() } } }
    kotlin.concurrent.thread(isDaemon = true) { kotlinx.coroutines.runBlocking { bridge.secret.collect { writeSecrets() } } }
    // For tests: who's asking to join and the two emoji the host would see, one "name code" line each.
    val lobbyFile = java.io.File("build/demo-lobby.txt").apply { writeText("") }
    kotlin.concurrent.thread(isDaemon = true) {
        kotlinx.coroutines.runBlocking { host.lobby.collect { list -> lobbyFile.writeText(list.joinToString("") { "${it.profile.name}\t${it.code}\t${it.web}\n" }) } }
    }
    while (true) {
        Thread.sleep(2_000)
        val s = host.state.value
        val pos = s.positionAt(host.meshNow())
        val people = host.roster.value.filter { !it.isHost }.joinToString("  ") { m ->
            val st = m.stats
            "${m.profile.name}: " + if (st == null) "-" else "err=${"%.0f".format(st.syncErrorMs)}ms rtt=${"%.1f".format(st.clockRttMs)} speed=${st.speed} buf=${st.buffering} watching=${st.watching}"
        }
        println("[state] epoch=${s.epoch} playing=${s.playing} waiting=${s.waiting} pos=${pos}ms | $people")
    }
}

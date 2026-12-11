// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.core.party

import io.github.amruthwo.slackr.core.ClientLog
import io.github.amruthwo.slackr.core.Cmd
import io.github.amruthwo.slackr.core.CmdAction
import io.github.amruthwo.slackr.core.Contributor
import io.github.amruthwo.slackr.core.Hello
import io.github.amruthwo.slackr.core.Member
import io.github.amruthwo.slackr.core.Mesh
import io.github.amruthwo.slackr.core.MeshInfo
import io.github.amruthwo.slackr.core.Msg
import io.github.amruthwo.slackr.core.Names
import io.github.amruthwo.slackr.core.NodeStats
import io.github.amruthwo.slackr.core.Ping
import io.github.amruthwo.slackr.core.PlaybackState
import io.github.amruthwo.slackr.core.PlaylistState
import io.github.amruthwo.slackr.core.Pong
import io.github.amruthwo.slackr.core.Ports
import io.github.amruthwo.slackr.core.Profile
import io.github.amruthwo.slackr.core.ProfileMsg
import io.github.amruthwo.slackr.core.Ready
import io.github.amruthwo.slackr.core.Refuse
import io.github.amruthwo.slackr.core.Roster
import io.github.amruthwo.slackr.core.Sequencer
import io.github.amruthwo.slackr.core.Welcome
import io.github.amruthwo.slackr.core.WifiCredentials
import io.github.amruthwo.slackr.core.Wire
import io.github.amruthwo.slackr.core.net.BeaconSender
import io.github.amruthwo.slackr.core.net.FrameTransport
import io.github.amruthwo.slackr.core.net.HttpServer
import io.github.amruthwo.slackr.core.net.LanBeacon
import io.github.amruthwo.slackr.core.net.Transport
import io.github.amruthwo.slackr.core.crypto.Link
import io.github.amruthwo.slackr.core.crypto.NotAHandshake
import io.github.amruthwo.slackr.core.crypto.Knock
import io.github.amruthwo.slackr.core.crypto.KnockMsg
import io.github.amruthwo.slackr.core.crypto.Admission
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import io.github.amruthwo.slackr.core.Burst
import io.github.amruthwo.slackr.core.ChatDelete
import io.github.amruthwo.slackr.core.ChatHistory
import io.github.amruthwo.slackr.core.ChatMsg
import io.github.amruthwo.slackr.core.ChatRoom
import io.github.amruthwo.slackr.core.RoomSnapshot
import io.github.amruthwo.slackr.core.ChatImage
import io.github.amruthwo.slackr.core.ImageStore
import io.github.amruthwo.slackr.core.React
import io.github.amruthwo.slackr.core.Typing
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread

/**
 * Hosting a party (Phase 2: one hop). This device is the timekeeper and sequencer: Android joiners connect on
 * [NodePorts.peer], browsers on `/ws`, and everyone fetches media from here. Media another phone contributed is
 * passed through from that phone.
 */
class PartyHost(
    private val platform: Platform,
    profile: Profile,
    private val meshValue: Mesh,
    private val ports: NodePorts = NodePorts(),
    /** This device's hotspot, if it runs one: handed to Android joiners so they remember it. */
    private val wifi: () -> WifiCredentials? = { null },
    /** Announce the party on the LAN with UDP beacons. */
    private val announce: Boolean = true,
    /** This device plays the video too (false for a headless host, like the demo). */
    private val watching: Boolean = true,
    /** Reopening a room: its playlist, position and chat. */
    private val restore: RoomSnapshot? = null,
    /** This device's key pair for private messages (none: it can't send or get them). */
    private val dmKeys: io.github.amruthwo.slackr.core.crypto.Nacl.KeyPair? = null,
    /** This device's node key: the party's rules go out signed with it (SPEC §7). */
    private val keys: io.github.amruthwo.slackr.core.NodeKeys? = null,
    /** Taking over from a host that went quiet or handed over (SPEC §5.1). */
    private val takeover: Takeover? = null,
) : Party {
    override val isHost = true
    /** Which host this is in the party's life: one more than the host it took over from. */
    val term: Long = (takeover?.term ?: 0L) + 1
    private val _me = MutableStateFlow(profile)
    override val me: StateFlow<Profile> = _me
    override val mesh: StateFlow<MeshInfo?> = MutableStateFlow(meshValue.info)
    private val _playlist = MutableStateFlow(PlaylistState())
    override val playlist: StateFlow<PlaylistState> = _playlist
    private val _state = MutableStateFlow(PlaybackState())
    override val state: StateFlow<PlaybackState> = _state
    private val _roster = MutableStateFlow<List<Member>>(emptyList())
    override val roster: StateFlow<List<Member>> = _roster
    private val _status = MutableStateFlow(LinkStatus.CONNECTING)
    override val status: StateFlow<LinkStatus> = _status
    override val problem: StateFlow<String?> = MutableStateFlow(null)
    override val hostAddress = "127.0.0.1"
    override val phoneAddresses: List<String> get() = sessions.values.mapNotNull { (it as? Session)?.takeIf { s -> !s.web }?.address }.distinct()
    override val httpPort get() = http.boundPort

    private val mediaToken = Link.mediaToken(meshValue.meshKey)
    private val images = ImageStore()
    private val room = ChatRoom(images = images)
    private val _chat = MutableStateFlow<List<ChatMsg>>(emptyList())
    override val chat: StateFlow<List<ChatMsg>> = _chat
    private val _typing = MutableStateFlow<Map<String, Long>>(emptyMap())
    override val typing: StateFlow<Map<String, Long>> = _typing

    // Private messages: sealed end to end; the host only passes them on (or keeps them a day for someone who's away).
    /** Every DM key seen in this party, so a message still opens after its sender has left. */
    private val dmKeyBook = ConcurrentHashMap<String, ByteArray>()
    private val inbox by lazy { io.github.amruthwo.slackr.core.DmInbox(_me.value.nodeId, dmKeys) { dmKeyBook[it] } }
    private val postbox = io.github.amruthwo.slackr.core.DmPostbox()
    private val _dms = MutableStateFlow<List<io.github.amruthwo.slackr.core.DmMsg>>(emptyList())
    override val dms: StateFlow<List<io.github.amruthwo.slackr.core.DmMsg>> = _dms

    override fun sendDm(to: String, text: String, replyTo: String?): Boolean {
        val dm = inbox.send(to, text, replyTo, System.currentTimeMillis()) ?: return false
        route(dm.copy(from = _me.value.nodeId, sentAtMs = System.currentTimeMillis()))
        _dms.value = inbox.all()
        return true
    }

    override fun dmSafetyCode(nodeId: String): String? {
        val mine = dmKeys?.public ?: return null
        return io.github.amruthwo.slackr.core.DmBox.safetyCode(mine, dmKeyBook[nodeId] ?: return null)
    }

    private fun route(dm: io.github.amruthwo.slackr.core.Dm) {
        if (dm.to == _me.value.nodeId) { inbox.receive(dm)?.let { _dms.value = inbox.all() }; return }
        val s = sessions[dm.to]
        if (s != null) s.send(dm) else postbox.keep(dm)
    }

    private fun learnKeys(members: List<Member>) {
        members.forEach { m -> io.github.amruthwo.slackr.core.DmBox.decodeKey(m.profile.dmKey)?.let { dmKeyBook[m.profile.nodeId] = it } }
    }
    private val _bursts = MutableSharedFlow<Burst>(extraBufferCapacity = 64)
    override val bursts: SharedFlow<Burst> = _bursts
    private val burstTimes = ConcurrentHashMap<String, ArrayDeque<Long>>()
    private val sequencer = Sequencer(platform::nowNs, term = term)

    // ------------------------------------------------------------------ moderation (SPEC §7; the host is the referee)

    private val moderation = io.github.amruthwo.slackr.core.Moderation(profile.nodeId, platform::nowNs)
    private val _mod = MutableStateFlow(moderation.state)
    override val mod: StateFlow<io.github.amruthwo.slackr.core.ModState> = _mod
    /** People who've been in this party since it started: with "approve new joiners", only new faces wait. */
    private val admitted = ConcurrentHashMap.newKeySet<String>()

    override fun moderate(cmd: io.github.amruthwo.slackr.core.ModCmd) = applyMod(_me.value, cmd)

    /** The rules as they go out: signed, when this device has a key. */
    private fun modOut() = keys?.let { io.github.amruthwo.slackr.core.ModSig.sign(moderation.state, it) } ?: moderation.state

    private fun modChanged() {
        val out = modOut()
        _mod.value = out
        broadcast(out)
        refreshRoster(force = true)
    }

    /** Signed moderation requests already used: each counts once. */
    private val usedSigs = LinkedHashSet<String>()

    /** A moderation request from someone behind a bridge must be signed by them (phones), so a bridge can't fake one. */
    private fun trusted(peer: Peer, cmd: io.github.amruthwo.slackr.core.ModCmd): Boolean {
        if (peer !is Remote || peer.web) return true
        val nodeId = peer.profile?.nodeId ?: return false
        if (!io.github.amruthwo.slackr.core.ModSig.verify(cmd, nodeId, System.currentTimeMillis())) return false
        synchronized(usedSigs) {
            if (!usedSigs.add(cmd.sig)) return false
            if (usedSigs.size > 500) usedSigs.remove(usedSigs.first())
        }
        return true
    }

    // ------------------------------------------------------------------ games (trivia night)

    private val trivia = io.github.amruthwo.slackr.core.TriviaGame(nowNs = platform::nowNs, present = { _roster.value.map { it.profile.nodeId } })
    private val _game = MutableStateFlow(io.github.amruthwo.slackr.core.GameState())
    override val game: StateFlow<io.github.amruthwo.slackr.core.GameState> = _game

    override fun gameCmd(cmd: io.github.amruthwo.slackr.core.GameCmd) = gameFrom(_me.value, cmd)

    /** Who may start or stop a game: as with the playlist (anyone in open mode, moderators in moderated), never if muted. */
    private fun mayRunGames(nodeId: String) =
        moderation.muted(nodeId) == null && (moderation.state.mode == io.github.amruthwo.slackr.core.PartyMode.OPEN || moderation.isMod(nodeId))

    private fun gameFrom(p: Profile, cmd: io.github.amruthwo.slackr.core.GameCmd) {
        when (cmd.action) {
            io.github.amruthwo.slackr.core.GameAction.START -> if (mayRunGames(p.nodeId) && !plays.state.running &&
                trivia.start(p.nodeId, p.name, cmd.rounds ?: 3, cmd.perRound ?: 5)) note("${p.name} started Trivial Dispute.")
            io.github.amruthwo.slackr.core.GameAction.VOTE -> trivia.vote(p.nodeId, p.name, cmd.category ?: return)
            io.github.amruthwo.slackr.core.GameAction.ANSWER -> trivia.answer(p.nodeId, p.name, cmd.questionId ?: return, cmd.pick ?: return)
            io.github.amruthwo.slackr.core.GameAction.DISPUTE -> trivia.dispute(p.nodeId, p.name, cmd.questionId ?: return)
            io.github.amruthwo.slackr.core.GameAction.PASS -> trivia.pass(p.nodeId, p.name, out = true)
            io.github.amruthwo.slackr.core.GameAction.JOIN -> trivia.pass(p.nodeId, p.name, out = false)
            io.github.amruthwo.slackr.core.GameAction.END ->
                if (p.nodeId == trivia.state.startedBy || moderation.isMod(p.nodeId)) trivia.end()
        }
    }

    // The other party games: one game at a time, trivia included.
    private val plays = io.github.amruthwo.slackr.core.PlayRunner(nowNs = platform::nowNs,
        everyone = { _roster.value.map { it.profile.nodeId to it.profile.name } })
    private val _play = MutableStateFlow(io.github.amruthwo.slackr.core.PlayState())
    override val play: StateFlow<io.github.amruthwo.slackr.core.PlayState> = _play
    private val _secret = MutableStateFlow<io.github.amruthwo.slackr.core.PlaySecret?>(null)
    override val secret: StateFlow<io.github.amruthwo.slackr.core.PlaySecret?> = _secret
    private val _ink = MutableStateFlow(io.github.amruthwo.slackr.core.InkBoard())
    override val ink: StateFlow<io.github.amruthwo.slackr.core.InkBoard> = _ink
    override fun playCmd(cmd: io.github.amruthwo.slackr.core.PlayCmd) = playFrom(_me.value, cmd)
    override fun draw(ink: io.github.amruthwo.slackr.core.Ink) = plays.ink(_me.value.nodeId, ink)

    private fun playFrom(p: Profile, cmd: io.github.amruthwo.slackr.core.PlayCmd) {
        when (cmd.action) {
            io.github.amruthwo.slackr.core.PlayAction.START -> if (mayRunGames(p.nodeId) && !trivia.state.running &&
                plays.start(p.nodeId, p.name, cmd.kind ?: return, cmd.rounds, cmd.deck, cmd.seconds))
                note("${p.name} started ${io.github.amruthwo.slackr.core.PlayKind.title(cmd.kind)}.")
            io.github.amruthwo.slackr.core.PlayAction.END ->
                if (p.nodeId == plays.state.startedBy || moderation.isMod(p.nodeId)) plays.end()
            else -> if (moderation.muted(p.nodeId) == null || cmd.action != io.github.amruthwo.slackr.core.PlayAction.GUESS) {
                // Joining part way: their cards (or role, or word) and the drawing so far.
                val catchUp = plays.cmd(p.nodeId, p.name, cmd)
                if (p.nodeId != _me.value.nodeId) catchUp.forEach { m -> sessions[p.nodeId]?.send(m) }
            }
        }
    }

    private fun playChanged(s: io.github.amruthwo.slackr.core.PlayState) {
        val was = _play.value
        _play.value = s
        broadcast(s)
        if (s.phase == io.github.amruthwo.slackr.core.PlayPhase.OVER && was.phase != io.github.amruthwo.slackr.core.PlayPhase.OVER && s.gameId == was.gameId) {
            val title = io.github.amruthwo.slackr.core.PlayKind.title(s.kind)
            val names = s.winners.map { s.names[it] ?: nameOf(it) }
            note(when {
                names.isEmpty() -> "$title is over."
                names.size == 1 -> "🏆 ${names[0]} won $title."
                else -> "🏆 ${names.joinToString(" and ")} tied at $title."
            })
        }
    }

    private fun gameChanged(s: io.github.amruthwo.slackr.core.GameState) {
        val was = _game.value
        _game.value = s
        broadcast(s)
        if (s.phase == io.github.amruthwo.slackr.core.GamePhase.OVER && was.phase != io.github.amruthwo.slackr.core.GamePhase.OVER && s.gameId == was.gameId) {
            val names = s.winners.map { s.names[it] ?: nameOf(it) }
            note(when {
                names.isEmpty() -> "Trivial Dispute is over."
                names.size == 1 -> "🏆 ${names[0]} won Trivial Dispute with ${s.scores[s.winners[0]]} points."
                else -> "🏆 ${names.joinToString(" and ")} tied at Trivial Dispute with ${s.scores[s.winners[0]]} points each."
            })
        }
    }

    // ------------------------------------------------------------------ heirs and handing over (SPEC §5.1)

    @Volatile private var lastHeirs: io.github.amruthwo.slackr.core.Heirs? = null

    /** Who takes over if this phone goes quiet: phones (not browsers) that said how to reach them, longest here first. */
    private fun heirs(): io.github.amruthwo.slackr.core.Heirs = io.github.amruthwo.slackr.core.Heirs(term,
        sessions.values.filter { !it.web && it.canHost && it.reach != null && it.profile != null }
            .sortedWith(compareBy({ it.joinedAtNs }, { it.profile!!.nodeId }))
            .map { p ->
                val r = p.reach!!
                val seen = (p as? Session)?.address
                io.github.amruthwo.slackr.core.Heir(p.profile!!.nodeId, p.profile!!.name,
                    (listOfNotNull(seen) + r.addresses).distinct(), r.peerPort, r.httpPort, r.wifi, r.hotspotHost)
            })

    private fun refreshHeirs() {
        val h = heirs()
        if (h == lastHeirs) return
        lastHeirs = h
        broadcast(h)
    }

    /** The phone that would take over now, if any. */
    val heir: io.github.amruthwo.slackr.core.Heir? get() = (lastHeirs ?: heirs()).heirs.firstOrNull()

    /**
     * Leaving without ending the party: tells everyone [heir] takes over now. Returns false if there's nobody to hand
     * over to. Stop this host shortly after (the message needs a moment to go).
     */
    /**
     * Another copy of this party is running on the same network and this one gives way: everyone here reconnects to
     * that host (the caller then joins it too). See [io.github.amruthwo.slackr.core.Moved].
     */
    fun moveEveryone(address: String, peerPort: Int, httpPort: Int) {
        note("This party is joining up with the other copy of it on this network.")
        broadcast(io.github.amruthwo.slackr.core.Moved(address, peerPort, httpPort))
    }

    fun handOver(): Boolean {
        val h = heir ?: return false
        broadcast(io.github.amruthwo.slackr.core.Handover(h.nodeId, term))
        return true
    }

    private fun nameOf(nodeId: String): String =
        if (nodeId == _me.value.nodeId) _me.value.name else sessions[nodeId]?.profile?.name ?: "someone"

    private fun note(text: String) = chatChanged(room.note(text))

    private fun applyMod(by: Profile, cmd: io.github.amruthwo.slackr.core.ModCmd) {
        val target = cmd.target?.let(::nameOf)
        val out = moderation.apply(by.nodeId, by.name, cmd, ::nameOf) ?: return
        when (out) {
            is io.github.amruthwo.slackr.core.Moderation.Outcome.Approved -> sequencer.command(_me.value.nodeId, Cmd(CmdAction.ADD, item = out.item))
            is io.github.amruthwo.slackr.core.Moderation.Outcome.Announce -> note(out.text)
            is io.github.amruthwo.slackr.core.Moderation.Outcome.DeleteMsg -> room.delete(out.msgId, by.nodeId, isHost = true)?.let(::chatChanged)
            is io.github.amruthwo.slackr.core.Moderation.Outcome.Kick -> {
                val banned = cmd.action == io.github.amruthwo.slackr.core.ModAction.BAN
                note("${by.name} ${if (banned) "banned" else "removed"} $target.")
                sessions[out.nodeId]?.refuse(if (banned) "A moderator banned you from this party." else "A moderator removed you from the party. You can rejoin with the invite.")
            }
            io.github.amruthwo.slackr.core.Moderation.Outcome.Done -> {}
        }
        modChanged()
    }

    /** A playlist command from [from], as the rules allow: done, turned into a suggestion, or dropped. */
    private fun playlistCmd(from: Profile, cmd: Cmd) {
        // Added for a browser behind [from]: theirs, under their rules. Anyone else's id is ignored.
        val forWeb = cmd.forNodeId?.takeIf { cmd.action == CmdAction.ADD }?.let { browserBehind(from, it) ?: askedFor(from, it) }
        if (cmd.forNodeId != null && cmd.action == CmdAction.ADD && forWeb == null) return
        val who = forWeb ?: from
        when (moderation.playlist(who.nodeId, cmd.action)) {
            io.github.amruthwo.slackr.core.Verdict.ALLOW -> sequencer.command(who.nodeId, sanitize(from, cmd, forWeb))
            io.github.amruthwo.slackr.core.Verdict.SUGGEST -> sanitize(from, cmd, forWeb).item?.let { moderation.suggest(it, who.name); modChanged() }
            io.github.amruthwo.slackr.core.Verdict.DENY -> {}
        }
    }

    /** Approve-new-joiners: holds a newcomer in the lobby until the host answers. True to let them in. */
    private fun holdForApproval(p: Profile, web: Boolean, sendNow: (String) -> Unit): Boolean {
        val held = Wire.encode(io.github.amruthwo.slackr.core.Held("Waiting for the host to let you in…"))
        val id = java.util.UUID.randomUUID().toString()
        val answer = java.util.concurrent.CompletableFuture<Boolean>()
        answers[id] = answer
        _lobby.value = _lobby.value.filter { it.profile.nodeId != p.nodeId } + Guest(id, p, "", web)
        try {
            // Said again every 10 s, which also keeps their link from timing out while they wait (up to 5 minutes).
            repeat(30) {
                if (stopped || runCatching { sendNow(held) }.isFailure) return false
                val yes = runCatching { answer.get(10, java.util.concurrent.TimeUnit.SECONDS) }.getOrNull()
                if (yes != null) return yes
            }
            return false
        } finally {
            answers -= id
            _lobby.value = _lobby.value.filter { it.id != id }
        }
    }
    /** Everyone in the party but this device, linked here or behind a bridge. */
    private val sessions = ConcurrentHashMap<String, Peer>()
    @Volatile private var myStats: NodeStats? = null
    @Volatile private var stopped = false
    private var peerServer: ServerSocket? = null

    private val http = HttpServer(
        ports.http,
        resolve = NodeHttp(platform, ::upstreamFor, serveWeb = true, mediaToken = mediaToken, images = images)::resolve,
        onWebSocket = { Session(it, web = true).run() },
        log = platform::log,
    )
    private val beacons = BeaconSender({
        LanBeacon(meshId = meshValue.meshId, name = meshValue.name, hostName = _me.value.name,
            hostEmoji = _me.value.emoji, people = sessions.size + 1, peerPort = ports.peer, httpPort = http.boundPort,
            host = true, hostNodeId = _me.value.nodeId)
    })

    init {
        trivia.onState = ::gameChanged
        plays.onState = ::playChanged
        plays.onSecret = { id, sec -> if (id == _me.value.nodeId) _secret.value = sec else sessions[id]?.send(sec) }
        plays.onInk = { ink -> _ink.value = plays.board; broadcast(ink) }
        trivia.onNote = { note(it) }
        sequencer.onPlaylist = { p -> _playlist.value = p; broadcast(p) }
        sequencer.onState = { s -> _state.value = s; broadcast(s) }
    }

    /** Starts the servers. Throws if a port is taken (another party already running here). */
    fun start() {
        http.start()
        val ss = ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(ports.peer)) }
        peerServer = ss
        thread(name = "peer-accept", isDaemon = true) {
            try {
                while (!ss.isClosed) {
                    val socket = ss.accept()
                    socket.tcpNoDelay = true
                    socket.soTimeout = 15_000 // joiners ping every second: silence means gone
                    thread(name = "peer-session", isDaemon = true) { Session(FrameTransport(socket), web = false).run() }
                }
            } catch (e: Exception) {
                if (!stopped) platform.log("peer server stopped: $e")
            }
        }
        sequencer.join(_me.value.nodeId, watching = watching)
        takeover?.let { t ->
            // New mesh time is this phone's clock: move the old mesh times over.
            val shift = t.atLocalNs - t.oldMeshNs
            moderation.takeOver(t.mod, _me.value.nodeId, ownerHere = t.mod.owner != t.oldHost, shiftNs = shift)
            _mod.value = modOut()
            val elapsed = (platform.nowNs() - t.atLocalNs) / 1_000_000
            sequencer.resume(t.playlist, t.state, t.positionMs + if (t.state.playing) elapsed else 0)
            room.restore(t.chat)
            _chat.value = room.history()
            trivia.restoreDaily(t.daily)
            _game.value = trivia.state
            platform.log("took over hosting (term $term)")
        }
        restore?.let {
            it.mod?.let(moderation::restore)
            _mod.value = moderation.state
            sequencer.restore(it.playlist, it.positionMs)
            room.restore(it.chat)
            _chat.value = room.history()
            trivia.restoreDaily(it.daily)
            _game.value = trivia.state
        }
        thread(name = "sequencer-tick", isDaemon = true) {
            var n = 0
            while (!stopped) {
                sequencer.tick()
                trivia.tick()
                plays.tick()
                if (n % 10 == 0 && moderation.expire()) modChanged()
                if (n % 50 == 0) platform.relayCache?.let { sequencer.holding(_me.value.nodeId, it.holding()) }
                if (n++ % 20 == 0) refreshRoster()
                Thread.sleep(100)
            }
        }
        if (announce) beacons.start()
        refreshRoster()
        _status.value = LinkStatus.CONNECTED
    }

    override fun stop() {
        stopped = true
        beacons.stop()
        runCatching { peerServer?.close() }
        http.stop()
        sessions.values.forEach { it.close() }
        sessions.clear()
        _status.value = LinkStatus.STOPPED
    }

    // ------------------------------------------------------------------ Party

    override fun meshNow(): Long = platform.nowNs()
    override fun clockInfo() = ClockInfo(ready = true, offsetNs = 0, bestRttNs = 0, samples = 0)
    override fun mediaUrl(contentHash: String) = "http://127.0.0.1:${http.boundPort}/media/$contentHash?a=$mediaToken"

    override fun command(cmd: Cmd) = playlistCmd(_me.value, cmd)

    override fun ready(itemId: String) = sequencer.ready(_me.value.nodeId, itemId)

    override fun reportStats(stats: NodeStats) { myStats = stats }

    override fun imageUrl(hash: String) = "http://127.0.0.1:${http.boundPort}/img/$hash?a=$mediaToken"
    override fun uploadImage(bytes: ByteArray): ChatImage? = images.put(bytes)
    override fun postChat(msg: ChatMsg) { room.post(msg, _me.value)?.let(::chatChanged) }
    override fun react(msgId: String, emoji: String) { room.react(msgId, emoji, _me.value.nodeId)?.let(::chatChanged) }
    override fun deleteChat(msgId: String) { room.delete(msgId, _me.value.nodeId, isHost = true)?.let(::chatChanged) }
    override fun postAsk(msgId: String, ask: io.github.amruthwo.slackr.core.LinkAsk) = askFrom(_me.value, io.github.amruthwo.slackr.core.AskPost(msgId, ask))
    override fun answerAsk(answer: io.github.amruthwo.slackr.core.AskAnswer) = answerFrom(_me.value, answer)

    /** A browser's download request, from the phone it joined through. */
    private fun askFrom(from: Profile, p: io.github.amruthwo.slackr.core.AskPost) {
        val browser = browserBehind(from, p.ask.forNodeId) ?: return
        if (!moderation.chat(browser.nodeId)) return
        room.postAsk(p.msgId, p.ask, browser)?.let(::chatChanged)
    }

    private fun answerFrom(from: Profile, a: io.github.amruthwo.slackr.core.AskAnswer) {
        val asker = room.find(a.msgId)?.ask?.let { browserBehind(from, it.forNodeId) != null } == true
        room.answerAsk(a.msgId, from, a.action, a.percent, a.error, canDecline = from.nodeId == _me.value.nodeId || moderation.isMod(from.nodeId),
            forAsker = asker)
            ?.let(::chatChanged)
    }
    override fun typing() = broadcast(Typing(_me.value.nodeId))
    override fun burst(emoji: String) { if (allowBurst(_me.value.nodeId)) broadcast(Burst(emoji, _me.value.nodeId)) }

    /** The room as it stands, to save and reopen later. */
    fun snapshot(nowWallMs: Long = System.currentTimeMillis()) = RoomSnapshot(
        mesh = meshValue, playlist = _playlist.value, positionMs = _state.value.positionAt(platform.nowNs()),
        chat = room.history(), savedAtMs = nowWallMs, mod = moderation.state, daily = trivia.state.daily,
    )

    private fun chatChanged(m: ChatMsg) {
        _chat.value = room.history()
        broadcast(m)
    }

    /** Live reactions: at most 8 per 4 s from each person, so nobody can bury the video. */
    private fun allowBurst(nodeId: String): Boolean {
        val now = System.currentTimeMillis()
        val times = burstTimes.getOrPut(nodeId) { ArrayDeque() }
        synchronized(times) {
            while (times.isNotEmpty() && now - times.first() > 4_000) times.removeFirst()
            if (times.size >= 8) return false
            times.addLast(now)
            return true
        }
    }

    override fun updateProfile(profile: Profile) {
        _me.value = profile.copy(name = uniqueName(profile.nodeId, profile.name))
        refreshRoster(force = true)
    }

    // ------------------------------------------------------------------ internals

    /**
     * A contributed item's sources are whoever sent it, and its contributor them too, or the browser they added it
     * for, whatever the message claims.
     */
    private fun sanitize(from: Profile, cmd: Cmd, forWeb: Profile? = null): Cmd {
        if (cmd.action != CmdAction.ADD) return cmd
        val item = cmd.item ?: return cmd
        val by = forWeb ?: from
        return cmd.copy(item = item.copy(contributor = Contributor(by.nodeId, by.name), sources = listOf(from.nodeId)), forNodeId = null)
    }

    /** [forId], if it's a browser that joined through [from]'s phone (straight to this one, when [from] is the host). */
    /** [from] took on browser [forId]'s download request, so it adds the result for them (wherever that browser joined). */
    private fun askedFor(from: Profile, forId: String): Profile? =
        if (room.tookFor(from.nodeId, forId)) sessions[forId]?.takeIf { it.web }?.profile else null

    private fun browserBehind(from: Profile, forId: String): Profile? {
        val p = sessions[forId]?.takeIf { it.web } ?: return null
        val behind = if (from.nodeId == _me.value.nodeId) p !is Remote else (p as? Remote)?.parent == from.nodeId
        return if (behind) p.profile else null
    }

    // ------------------------------------------------------------------ ask to join

    /** Someone without an invite asking to come in, and the two emoji both screens show. */
    data class Guest(val id: String, val profile: Profile, val code: String, val web: Boolean)

    private val _lobby = MutableStateFlow<List<Guest>>(emptyList())
    val lobby: StateFlow<List<Guest>> = _lobby
    private val answers = ConcurrentHashMap<String, java.util.concurrent.CompletableFuture<Boolean>>()

    /** Lets a guest in (or not). */
    fun answer(guestId: String, admit: Boolean) { answers[guestId]?.complete(admit) }

    private fun lobbyWait(raw: Transport, knock: KnockMsg, web: Boolean) {
        if (_lobby.value.size >= 10) { runCatching { Knock.turnAway(raw, "Too many people are waiting. Try again in a minute.") }; return }
        val pending = runCatching { Knock.Pending(raw, knock) }.getOrNull() ?: return
        val id = java.util.UUID.randomUUID().toString()
        val guest = Guest(id, pending.profile.copy(name = Profile.cleanName(pending.profile.name).ifEmpty { "Someone" }), pending.code, web)
        val answer = java.util.concurrent.CompletableFuture<Boolean>()
        answers[id] = answer
        _lobby.value = _lobby.value.filter { it.profile.nodeId != guest.profile.nodeId } + guest
        platform.log("${guest.profile.name} asks to join (${guest.code})")
        try {
            val yes = runCatching { answer.get(2, java.util.concurrent.TimeUnit.MINUTES) }.getOrDefault(false)
            if (yes) {
                val w = if (web) null else wifi()
                pending.admit(Admission(meshValue.meshId, meshValue.meshKey, meshValue.name, w?.ssid, w?.passphrase))
            } else pending.deny("The host didn't let you in this time.")
        } catch (e: Exception) {
            // they gave up
        } finally {
            answers -= id
            _lobby.value = _lobby.value.filter { it.id != id }
        }
    }


    private fun upstreamFor(contentHash: String): String? {
        val item = _playlist.value.items.firstOrNull { it.contentHash == contentHash } ?: return null
        for (src in item.sources + sequencer.holdersOf(contentHash)) return sessions[src]?.mediaBase?.let { "$it/media/$contentHash" } ?: continue
        return null
    }

    private fun uniqueName(nodeId: String, name: String): String {
        val others = buildList {
            if (nodeId != _me.value.nodeId) add(_me.value.name)
            sessions.values.forEach { s -> s.profile?.takeIf { it.nodeId != nodeId }?.let { add(it.name) } }
        }
        return Names.uniqueIn(name, others)
    }

    private fun broadcast(msg: Msg, except: String? = null) {
        val text = Wire.encode(msg)
        // Bridges hand party-wide messages on to everyone behind them.
        sessions.forEach { (id, s) -> if (id != except && s is Session) s.sendText(text) }
    }

    @Synchronized
    private fun refreshRoster(force: Boolean = false) {
        val members = buildList {
            add(Member(_me.value.copy(role = moderation.roleOf(_me.value.nodeId)), isHost = true, hops = 0, stats = myStats))
            sessions.values.mapNotNull { s -> s.profile?.let { Member(it.copy(role = moderation.roleOf(it.nodeId)), hops = s.hops, stats = s.stats,
                via = (s as? Remote)?.parent?.ifEmpty { null }) } }
                .sortedBy { it.profile.name.lowercase() }
                .let { addAll(it) }
        }
        if (force || members != _roster.value) {
            learnKeys(members)
            _roster.value = members
            broadcast(Roster(members))
        }
        refreshHeirs()
    }

    /** Someone in the party: linked here ([Session]) or behind a bridge ([Remote]). */
    private abstract inner class Peer(val web: Boolean) {
        @Volatile var profile: Profile? = null
        @Volatile var stats: NodeStats? = null
        /** When they came in (the longest here take over first). */
        val joinedAtNs = platform.nowNs()
        /** An Android phone that could host. */
        @Volatile var canHost = false
        /** How to reach them if they take over. */
        @Volatile var reach: io.github.amruthwo.slackr.core.Reach? = null
        /** Links between here and them. */
        abstract val hops: Int
        /** Where their media can be fetched from here (`http://addr:port`), or null. */
        abstract val mediaBase: String?
        /** Sends to someone who's been let in. */
        abstract fun sendText(text: String)
        fun send(msg: Msg) = sendText(Wire.encode(msg))
        /** Sends now, let in or not (refusals and the lobby); throws if the link is gone. */
        abstract fun sendNow(text: String)
        /** Tells them why, then hangs up. */
        abstract fun refuse(why: String)
        abstract fun close()
    }

    /** Someone behind a bridge: what they send arrives in [Up]s on the bridge's link, and goes back in [Down]s. */
    private inner class Remote(val nodeId: String, val via: Session, web: Boolean, override val hops: Int, val parent: String) : Peer(web) {
        override val mediaBase get() = via.mediaBase
        override fun sendText(text: String) = via.sendText(Wire.encode(io.github.amruthwo.slackr.core.Down(nodeId, text)))
        override fun sendNow(text: String) { if (via.closed) throw java.io.IOException("bridge gone"); sendText(text) }
        override fun refuse(why: String) = sendText(Wire.encode(Refuse(why))) // the bridge hangs up after passing it on
        override fun close() = sendText(Wire.encode(io.github.amruthwo.slackr.core.Gone(nodeId)))
    }

    /** What a bridge passed up from someone behind it. */
    private fun fromBridge(via: Session, up: io.github.amruthwo.slackr.core.Up) {
        val inner = Wire.decode(up.msg) ?: return
        if (inner is Hello) {
            if (inner.profile.nodeId != up.from) return
            val r = Remote(up.from, via, up.web, up.hops + 1, up.parent)
            // Saying hello can wait in the lobby for minutes: never on the bridge's own thread.
            thread(name = "peer-hello", isDaemon = true) {
                runCatching { hello(r, inner) }.onFailure { platform.log("hello via ${via.profile?.name}: $it") }
            }
            return
        }
        val peer = sessions[up.from] as? Remote ?: return
        if (peer.via !== via) return
        handle(peer, inner)
    }

    private fun left(nodeId: String, peer: Peer) {
        if (sessions.remove(nodeId, peer)) {
            sequencer.leave(nodeId)
            room.reopenAsks(nodeId).forEach(::chatChanged)
            refreshRoster()
        }
    }

    /** What someone in the party sent, once they're in. */
    private fun handle(peer: Peer, msg: Msg) {
        val from = peer.profile ?: return
        when (msg) {
            is io.github.amruthwo.slackr.core.Cmd -> playlistCmd(from, msg)
            is io.github.amruthwo.slackr.core.ModCmd -> if (trusted(peer, msg)) applyMod(from, msg)
            is io.github.amruthwo.slackr.core.Reach -> { peer.reach = msg; refreshHeirs() }
            is io.github.amruthwo.slackr.core.GameCmd -> gameFrom(from, msg)
            is io.github.amruthwo.slackr.core.PlayCmd -> playFrom(from, msg)
            is io.github.amruthwo.slackr.core.Ink -> plays.ink(from.nodeId, msg)
            is io.github.amruthwo.slackr.core.Holding -> sequencer.holding(from.nodeId, msg.hashes.take(500))
            is Ready -> sequencer.ready(from.nodeId, msg.itemId)
            is NodeStats -> {
                // A browser only counts as watching once someone tapped "Tap to watch" on it.
                if (peer.stats?.watching != msg.watching) sequencer.join(from.nodeId, hops = peer.hops, watching = msg.watching)
                peer.stats = msg
            }
            is ProfileMsg -> if (msg.profile.nodeId == from.nodeId) {
                peer.profile = msg.profile.copy(name = uniqueName(from.nodeId, msg.profile.name), isWeb = peer.web)
                refreshRoster(force = true)
            }
            is ClientLog -> platform.log("web ${from.name}: ${msg.text.take(300)}")
            // Muted people and slow mode: dropped here, so a modified app can't get round them.
            is ChatMsg -> if (moderation.chat(from.nodeId)) room.post(msg, from)?.let(::chatChanged)
            is React -> if (moderation.muted(from.nodeId) == null) room.react(msg.msgId, msg.emoji, from.nodeId)?.let(::chatChanged)
            is ChatDelete -> room.delete(msg.msgId, from.nodeId, isHost = moderation.isMod(from.nodeId))?.let(::chatChanged)
            is io.github.amruthwo.slackr.core.AskPost -> askFrom(from, msg)
            is io.github.amruthwo.slackr.core.AskAnswer -> answerFrom(from, msg)
            is Typing -> if (moderation.muted(from.nodeId) == null) {
                _typing.value = _typing.value + (from.nodeId to System.currentTimeMillis())
                broadcast(Typing(from.nodeId), except = from.nodeId)
            }
            // Stamped with who really sent it; the box is checked by the one it's for.
            is io.github.amruthwo.slackr.core.Dm -> if (msg.box.length <= 16_000 && msg.to != from.nodeId && moderation.dm(from.nodeId, msg.to)) {
                route(msg.copy(from = from.nodeId, sentAtMs = System.currentTimeMillis()))
            }
            is Burst -> if (msg.emoji.length <= 16 && moderation.muted(from.nodeId) == null && allowBurst(from.nodeId)) {
                val b = Burst(msg.emoji, from.nodeId)
                _bursts.tryEmit(b)
                broadcast(b, except = from.nodeId)
            }
            else -> {}
        }
    }

    /** Lets [peer] in (returns their node id) or refuses them (null). */
    private fun hello(peer: Peer, h: Hello): String? {
        fun refuse(why: String): String? { runCatching { peer.sendNow(Wire.encode(Refuse(why))) }; return null }
        if (h.protocol != Ports.PROTOCOL_VERSION) {
            return refuse("This party runs a different version of the app (protocol ${Ports.PROTOCOL_VERSION}, you have ${h.protocol}). Update to join.")
        }
        if (h.meshId != null && h.meshId != meshValue.meshId) return refuse("That invitation is for a different party.")
        if (moderation.banned(h.profile.nodeId)) return refuse("You can't join this party.")
        val nodeId = h.profile.nodeId
        if (nodeId.isBlank() || nodeId == _me.value.nodeId) return refuse("Bad node id.")
        if (moderation.state.approveJoiners && nodeId !in admitted && !moderation.isMod(nodeId)) {
            val who = h.profile.copy(name = Profile.cleanName(h.profile.name).ifEmpty { "Guest" })
            if (!holdForApproval(who, peer.web, peer::sendNow)) return refuse("The host didn't let you in this time.")
        }
        admitted += nodeId
        peer.canHost = h.capabilities.canHost && !peer.web
        if (peer is Session) peer.httpPort = h.httpPort
        peer.profile = h.profile.copy(name = uniqueName(nodeId, Profile.cleanName(h.profile.name).ifEmpty { "Guest" }), isWeb = peer.web)
        sessions.put(nodeId, peer)?.takeIf { it !== peer }?.close() // the same phone reconnecting
        peer.send(Welcome(profile = _me.value, appVersion = platform.build.versionName, mesh = meshValue.info,
            sequencer = _me.value.nodeId, wifi = if (peer.web) null else wifi(),
            signKey = keys?.let { java.util.Base64.getEncoder().encodeToString(it.publicKey) }, term = term))
        peer.send(_playlist.value)
        peer.send(_state.value)
        peer.send(ChatHistory(room.history()))
        peer.send(modOut())
        peer.send(lastHeirs ?: heirs())
        peer.send(trivia.state)
        peer.send(plays.state)
        plays.joined(nodeId, peer.profile?.name ?: "Guest").forEach(peer::send) // their cards, role or card, and the drawing so far
        sequencer.join(nodeId, hops = peer.hops, watching = !peer.web)
        refreshRoster(force = true)
        postbox.collect(nodeId, System.currentTimeMillis()).forEach(peer::send) // messages that came while they were away
        val where = if (peer is Remote) "via ${peer.via.profile?.name}, ${peer.hops} hops" else "from ${(peer as Session).address}"
        platform.log("${peer.profile?.name} joined $where${if (peer.web) " (browser)" else ""}")
        return nodeId
    }

    private inner class Session(private val raw: Transport, web: Boolean) : Peer(web) {
        // Every link is sealed with the mesh key; run() replaces this with the sealed link after the handshake.
        @Volatile private var transport: Transport = raw
        override val hops = 1
        var httpPort = Ports.HTTP
        val address get() = transport.remoteAddress
        override val mediaBase get() = if (web) null else address?.let { "http://$it:$httpPort" }
        private val outbox = io.github.amruthwo.slackr.core.net.Outbox()
        @Volatile var closed = false
            private set

        // One sender thread per joiner: callers never touch the network, and one slow phone can't hold up the rest.
        private val sender = thread(name = "peer-send", isDaemon = true) {
            try {
                // Take first, then look up the link: it changes from raw to sealed while this waits.
                while (!closed) { val text = outbox.take(); transport.send(text) }
            } catch (e: InterruptedException) {
                // closing
            } catch (e: Exception) {
                close()
            }
        }

        override fun sendText(text: String) {
            if (closed || profile == null) return
            // Thousands of messages behind: hang up, and they rejoin with a fresh copy of everything.
            if (!outbox.offer(text)) { platform.log("${profile?.name} fell too far behind"); close() }
        }
        override fun sendNow(text: String) = transport.send(text)

        override fun refuse(why: String) {
            sendText(Wire.encode(Refuse(why)))
            thread(isDaemon = true) { Thread.sleep(500); close() }
        }

        override fun close() {
            closed = true
            sender.interrupt()
            raw.close()
        }

        fun run() {
            var id: String? = null
            try {
                transport = try {
                    Link.respond(raw, meshValue.meshKey)
                } catch (e: NotAHandshake) {
                    val knock = Knock.parse(e.text)
                    if (knock != null) lobbyWait(raw, knock, web)
                    // Else an app from before links were sealed: tell it why, in words it can read.
                    else runCatching { raw.send(Wire.encode(Refuse("This party needs a newer version of the app. Update to join."))) }
                    throw e
                }
                while (!stopped) {
                    val text = transport.receive() ?: break
                    val recvNs = platform.nowNs()
                    when (val msg = Wire.decode(text)) {
                        // Answer at once, on this thread, so the timestamps stay tight.
                        is Ping -> transport.send(Wire.encode(Pong(msg.seq, msg.clientSendNs, recvNs, platform.nowNs())))
                        is Hello -> id = hello(this, msg) ?: break
                        is io.github.amruthwo.slackr.core.Up -> if (profile != null) fromBridge(this, msg)
                        is io.github.amruthwo.slackr.core.Gone -> (sessions[msg.nodeId] as? Remote)?.takeIf { it.via === this }?.let { left(msg.nodeId, it) }
                        null -> {}
                        else -> handle(this, msg)
                    }
                }
            } catch (e: Exception) {
                if (e !is NotAHandshake) platform.log("${profile?.name ?: address} dropped: $e")
            } finally {
                close()
                id?.let { left(it, this) }
                // A bridge going takes everyone behind it (they'll come back through another, or this one again).
                sessions.forEach { (nodeId, p) -> if (p is Remote && p.via === this) left(nodeId, p) }
            }
        }
    }
}

/**
 * What a phone carries into hosting when it takes over (SPEC §5.1): the party as it last saw it, and where the video was.
 * [oldMeshNs] is the old host's clock at [atLocalNs] on this phone's clock, as this phone last knew it.
 */
data class Takeover(
    val mesh: Mesh,
    val playlist: PlaylistState,
    val state: PlaybackState,
    val positionMs: Long,
    val oldMeshNs: Long,
    val atLocalNs: Long,
    val chat: List<ChatMsg>,
    val mod: io.github.amruthwo.slackr.core.ModState,
    val oldHost: String,
    val term: Long,
    val daily: io.github.amruthwo.slackr.core.Daily? = null,
)

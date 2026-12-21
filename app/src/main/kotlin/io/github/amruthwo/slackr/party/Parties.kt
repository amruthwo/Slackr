// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.party

import kotlinx.coroutines.flow.first
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import io.github.amruthwo.slackr.Me
import io.github.amruthwo.slackr.Prefs
import io.github.amruthwo.slackr.core.Cmd
import io.github.amruthwo.slackr.core.CmdAction
import io.github.amruthwo.slackr.core.Invite
import io.github.amruthwo.slackr.core.Mesh
import io.github.amruthwo.slackr.core.Names
import io.github.amruthwo.slackr.core.WifiCredentials
import io.github.amruthwo.slackr.core.Wire
import io.github.amruthwo.slackr.core.net.BeaconListener
import io.github.amruthwo.slackr.core.net.FoundParty
import io.github.amruthwo.slackr.core.party.Party
import io.github.amruthwo.slackr.core.party.PartyClient
import io.github.amruthwo.slackr.core.party.PartyHost
import io.github.amruthwo.slackr.player.SyncedPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.ListSerializer
import java.net.Inet4Address
import java.net.NetworkInterface

/**
 * The watch party this phone is in, if any: hosting or joined, plus its player. Lives as long as the app;
 * [PartyService] keeps the app alive while a party is on.
 */
object Parties {
    /** Hotspot hosts are always here (Android's Wi-Fi Direct group owner address). */
    const val HOTSPOT_HOST = "192.168.49.1"

    private val _party = MutableStateFlow<Party?>(null)
    val party: StateFlow<Party?> = _party
    private val _mesh = MutableStateFlow<Mesh?>(null)
    /** Set while hosting: the mesh with its key, for invitations. */
    val mesh: StateFlow<Mesh?> = _mesh
    private val _invite = MutableStateFlow<Invite?>(null)
    /** How others join this party (the host's, or the one this phone joined with). */
    val invite: StateFlow<Invite?> = _invite
    var player: SyncedPlayer? = null; private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var jobs = listOf<Job>()
    private val main = Handler(Looper.getMainLooper())

    // ------------------------------------------------------------------ hosting

    /**
     * Starts hosting. [hotspot]: make this phone's own Wi-Fi network (else use the current Wi-Fi). [reopen]: a room
     * this phone hosted before: same key, name and hotspot, so phones and home-screen web apps reconnect by
     * themselves, with its playlist, bookmarks, position and chat.
     */
    fun host(context: Context, name: String, hotspot: Boolean, reopen: Mesh? = null) {
        leave(context)
        val me = Me.profile.value
        val now = System.currentTimeMillis()
        val wifi = if (hotspot) reopen?.wifi ?: Hotspot.newCredentials() else null
        val mesh = reopen?.copy(wifi = wifi, ownerNodeId = me.nodeId, lastUsed = now)
            ?: Mesh.create(name.ifBlank { "${me.name.substringBefore(' ')}'s party" }, me.nodeId, now, wifi).copy(lastUsed = now)
        val saved = reopen?.let { Rooms.load(context, it.meshId) }?.copy(mesh = mesh)
        val host = PartyHost(AndroidPlatform(context), me, mesh, wifi = { Hotspot.active() }, restore = saved,
            dmKeys = io.github.amruthwo.slackr.identity.Identity.dmKeys, keys = io.github.amruthwo.slackr.identity.Identity.keys)
        // The party's ports are fixed (join links name them), so a party already running on this phone, in another
        // copy of the app say (the debug build sits beside the release one), has them. Say so rather than crash, and
        // before saving the room or making a hotspot, so nothing's left half started.
        try {
            host.start()
        } catch (e: java.net.BindException) {
            host.stop()
            throw PartyBusyException()
        }
        saveMesh(mesh)
        if (wifi != null) Hotspot.start(context, wifi)
        hostSaver = scope.launch(Dispatchers.IO) {
            // Keep the room saved as it goes, so it can be reopened even if the phone dies.
            while (true) { kotlinx.coroutines.delay(30_000); Rooms.save(context, host.snapshot()) }
        }
        _mesh.value = mesh
        _invite.value = Invite(mesh.meshId, mesh.meshKey, mesh.name, wifi?.ssid, wifi?.passphrase,
            host = if (wifi != null) HOTSPOT_HOST else lanAddress())
        begin(context, host)
        watchForCopies(context.applicationContext, host, mesh)
    }

    /** Re-reads the address while hosting on someone else's Wi-Fi (it can change when the phone roams). */
    fun refreshInvite() {
        val m = _mesh.value ?: return
        val i = _invite.value ?: return
        if (m.wifi == null) _invite.value = i.copy(host = lanAddress())
    }

    // ------------------------------------------------------------------ joining

    /** Joins from an invitation (QR, link or a party found nearby). */
    fun join(context: Context, invite: Invite) {
        leave(context)
        val app = context.applicationContext
        _invite.value = invite
        val ssid = invite.ssid
        val pw = invite.passphrase
        if (ssid != null && pw != null && !WifiJoin.isOn(app, ssid)) {
            // Get on the host's hotspot first; Android asks the user to confirm.
            WifiJoin.connect(app, WifiCredentials(ssid, pw)) { main.post { if (_party.value == null && _invite.value == invite) connect(app, invite) } }
            startService(app)
        } else {
            connect(app, invite)
        }
    }

    private fun connect(context: Context, invite: Invite) {
        val host = invite.hostAddress ?: HOTSPOT_HOST
        // Remember the whole invite, so this party can be rejoined later without the QR code.
        if (invite.meshId.isNotBlank()) {
            val old = savedMeshes().firstOrNull { it.meshId == invite.meshId }
            val wifi = if (invite.ssid != null && invite.passphrase != null) WifiCredentials(invite.ssid!!, invite.passphrase!!) else old?.wifi
            saveMesh(Mesh(invite.meshId, invite.name ?: old?.name ?: "", invite.meshKey, old?.created ?: System.currentTimeMillis(),
                old?.ownerNodeId ?: "", wifi, host = invite.host ?: old?.host, lastUsed = System.currentTimeMillis()))
        }
        val app = context.applicationContext
        val client = PartyClient(AndroidPlatform(context), Me.profile.value, host, meshId = invite.meshId.ifBlank { null }, meshKey = invite.meshKey,
            onWifi = { /* Phase 2: the invite already carried it, and Android remembers the suggestion. */ },
            dmKeys = io.github.amruthwo.slackr.identity.Identity.dmKeys, bridge = true,
            keys = io.github.amruthwo.slackr.identity.Identity.keys,
            onTakeOver = { t -> main.post { takeOver(app, t) } },
            reachWifi = { _bridgeInvite.value?.let { i -> if (i.ssid != null && i.passphrase != null) WifiCredentials(i.ssid!!, i.passphrase!!) to i.hostAddress else null } })
        client.start()
        if (invite.meshId.isNotBlank()) io.github.amruthwo.slackr.Prefs.lastParty = invite.meshId
        begin(context, client)
    }

    // ------------------------------------------------------------------ taking over (SPEC §5.1)

    /**
     * The host went quiet (or handed over) and this phone is next in line: it hosts from here, with the party as it
     * last saw it. Its own hotspot (if it was extending the party) stays up, so the people behind it carry on.
     */
    private fun takeOver(app: Context, t: io.github.amruthwo.slackr.core.party.Takeover) {
        if (_party.value !is PartyClient) return
        jobs.forEach { it.cancel() }
        jobs = emptyList()
        player?.release()
        player = null
        val me = Me.profile.value
        val wifi = if (_bridging.value) Hotspot.active() else null
        val mesh = t.mesh.copy(name = t.mesh.name.ifBlank { _invite.value?.name ?: "Party" }, ownerNodeId = me.nodeId, wifi = wifi,
            lastUsed = System.currentTimeMillis())
        saveMesh(mesh)
        val host = PartyHost(AndroidPlatform(app), me, mesh, wifi = { Hotspot.active() },
            dmKeys = io.github.amruthwo.slackr.identity.Identity.dmKeys, keys = io.github.amruthwo.slackr.identity.Identity.keys, takeover = t)
        try {
            host.start()
        } catch (e: Exception) {
            android.util.Log.w("Party", "couldn't take over: $e")
            leave(app); return
        }
        io.github.amruthwo.slackr.Prefs.lastParty = null
        hostSaver = scope.launch(Dispatchers.IO) {
            while (true) { kotlinx.coroutines.delay(30_000); Rooms.save(app, host.snapshot()) }
        }
        _mesh.value = mesh
        _invite.value = _bridgeInvite.value ?: Invite(mesh.meshId, mesh.meshKey, mesh.name, host = lanAddress())
        _tookOver.tryEmit(Unit)
        begin(app, host)
        // If the old host comes back (or was there all along), the two copies join up rather than running side by side.
        watchForCopies(app, host, mesh)
    }

    private val _tookOver = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    /** This phone just took over hosting (the screen says so). */
    val tookOver: kotlinx.coroutines.flow.SharedFlow<Unit> = _tookOver

    /**
     * Joined through the host's hotspot and the host has gone: that Wi-Fi went with it. Join the hotspot of whoever
     * takes over (if they run one), so this phone can find them. Android asks first.
     */
    private suspend fun followHeir(app: Context, c: PartyClient) {
        kotlinx.coroutines.delay(3_000)
        val tried = mutableSetOf<String>()
        while (c.lostHost.value && _party.value === c) {
            val onHotspot = _invite.value?.ssid != null && WifiJoin.state.value !is WifiJoin.State.Idle
            val lost = WifiJoin.state.value is WifiJoin.State.Connecting || WifiJoin.state.value is WifiJoin.State.Failed
            val next = c.heirs.value.firstOrNull { it.nodeId != Me.profile.value.nodeId && it.wifi != null && it.nodeId !in tried }
            if (!onHotspot || !lost || next == null) { kotlinx.coroutines.delay(1_000); continue }
            tried += next.nodeId
            WifiJoin.connect(app, next.wifi!!) {}
            kotlinx.coroutines.delay(20_000)
        }
    }

    /** Leaves, letting the phone next in line host from here (instead of ending the party). False if nobody can. */
    fun handOverAndLeave(context: Context): Boolean {
        val h = _party.value as? PartyHost ?: return false
        val heir = h.heir
        if (!h.handOver()) return false
        // Remember who took over: reopening the room from Home then joins the party through them, not a second copy.
        _mesh.value?.let { m -> savedMeshes().firstOrNull { it.meshId == m.meshId }?.let { saveMesh(it.copy(handedTo = heir)) } }
        main.postDelayed({ if (_party.value === h) leave(context) }, 400)
        return true
    }

    /** Who'd host if this phone handed over now. */
    fun heirName(): String? = (_party.value as? PartyHost)?.heir?.name

    // ------------------------------------------------------------------ rejoining by itself (SPEC §3.3)

    /**
     * While on Home: if the party this phone was in (and didn't leave on purpose) is heard nearby, rejoin it.
     * Returns a function that stops looking.
     */
    fun rejoinWhenNearby(context: Context): () -> Unit {
        val id = io.github.amruthwo.slackr.Prefs.lastParty ?: return {}
        val key = knownKey(id) ?: return {}
        val app = context.applicationContext
        startLooking()
        val job = scope.launch {
            _nearby.collect { list ->
                val f = list.firstOrNull { it.beacon.meshId == id } ?: return@collect
                if (_party.value != null) return@collect
                join(app, Invite(id, meshKey = key, name = f.beacon.name, host = "${f.address}:${f.beacon.peerPort}"))
            }
        }
        return { job.cancel(); stopLooking() }
    }

    /** The party Home is waiting to rejoin, by name, if any. */
    fun waitingToRejoin(): String? = io.github.amruthwo.slackr.Prefs.lastParty?.let { id -> savedMeshes().firstOrNull { it.meshId == id }?.name?.ifBlank { "your party" } }

    fun forgetRejoin() { io.github.amruthwo.slackr.Prefs.lastParty = null }

    // ------------------------------------------------------------------ bridging (SPEC §3.1)

    private val _bridging = MutableStateFlow(false)
    /** This joined phone runs its own hotspot too, so people out of the host's range can join through it. */
    val bridging: StateFlow<Boolean> = _bridging
    private val _bridgeInvite = MutableStateFlow<Invite?>(null)
    /** How others join through this phone, once its hotspot is up. */
    val bridgeInvite: StateFlow<Invite?> = _bridgeInvite
    private var bridgeJob: Job? = null

    /**
     * Extends the party: this phone (a joiner) starts its own hotspot, and others join the party through it. On a
     * Wi-Fi Direct uplink it has to be a LocalOnlyHotspot (see [Hotspot.startLocal]); otherwise a Wi-Fi Direct group
     * on the uplink's channel, with a name that stays the same for this party.
     */
    @Suppress("DEPRECATION")
    fun extend(context: Context) {
        val c = _party.value as? PartyClient ?: return
        val app = context.applicationContext
        val joined = _invite.value ?: return
        _bridging.value = true
        if (c.hostAddress.startsWith("192.168.49.")) Hotspot.startLocal(app)
        else {
            val wm = app.getSystemService(Context.WIFI_SERVICE) as android.net.wifi.WifiManager
            Hotspot.start(app, Hotspot.credentialsFor(joined.meshKey, Me.profile.value.nodeId), wm.connectionInfo?.frequency ?: 0)
        }
        c.announce(true)
        bridgeJob?.cancel()
        bridgeJob = scope.launch {
            Hotspot.state.collect { st ->
                _bridgeInvite.value = (st as? Hotspot.State.On)?.let { on ->
                    Invite(joined.meshId, joined.meshKey, c.mesh.value?.name ?: joined.name, on.credentials.ssid, on.credentials.passphrase,
                        host = if (on.local) on.address else HOTSPOT_HOST)
                }
            }
        }
    }

    /** Stops extending the party (people who joined through this phone drop off). */
    fun stopExtending() {
        (_party.value as? PartyClient)?.announce(false)
        bridgeJob?.cancel(); bridgeJob = null
        if (_bridging.value) Hotspot.stop()
        _bridging.value = false
        _bridgeInvite.value = null
    }

    // ------------------------------------------------------------------ either

    private fun begin(context: Context, p: Party) {
        val app = context.applicationContext
        player?.release()
        player = SyncedPlayer(app, p)
        LocalAudio.start(app)
        _party.value = p
        ChatNotifier.reset()
        jobs = listOf(
            scope.launch { Me.profile.drop(1).collect { p.updateProfile(it) } },
            scope.launch { p.chat.collect { ChatNotifier.onChat(app, p, it) } },
            scope.launch { p.dms.collect { ChatNotifier.onDms(app, p, it) } },
            scope.launch { if (p is PartyClient) p.lostHost.collect { lost -> if (lost) followHeir(app, p) } },
            // Browsers' download requests this phone took on.
            scope.launch { if (io.github.amruthwo.slackr.share.AskTaker.canTake) io.github.amruthwo.slackr.share.AskTaker.run(app, p) },
            scope.launch {
                p.mesh.collect { info ->
                    val m = info?.let { i -> savedMeshes().firstOrNull { it.meshId == i.meshId } } ?: return@collect
                    if (m.name != info.name) saveMesh(m.copy(name = info.name))
                }
            },
        )
        startService(app)
    }

    /** Leaves (or ends, when hosting) the party. A hosted room is saved, to reopen later. */
    fun leave(context: Context) {
        io.github.amruthwo.slackr.Prefs.lastParty = null // left on purpose: don't rejoin by itself
        hostSaver?.cancel(); hostSaver = null
        stopWatchingCopies()
        stopExtending()
        (_party.value as? PartyHost)?.let { h -> runCatching { Rooms.save(context, h.snapshot()) } }
        jobs.forEach { it.cancel() }
        jobs = emptyList()
        player?.release()
        player = null
        LocalAudio.stop(context)
        _party.value?.stop()
        _party.value = null
        if (_mesh.value?.wifi != null) Hotspot.stop()
        _mesh.value = null
        _invite.value = null
        WifiJoin.release(context)
        Converter.jobs.value.forEach { Converter.cancel(it.id) }
        io.github.amruthwo.slackr.share.Streams.clear(context)
        context.applicationContext.stopService(Intent(context.applicationContext, PartyService::class.java))
    }

    private fun startService(app: Context) =
        ContextCompat.startForegroundService(app, Intent(app, PartyService::class.java))

    // ------------------------------------------------------------------ adding videos

    /** Adds a probed video: this phone serves it from now on. */
    fun add(p: LocalMedia.Probed, forNodeId: String? = null) {
        val party = _party.value ?: return
        LocalMedia.register(p)
        val me = Me.profile.value
        party.contribute(p.item.copy(contributor = io.github.amruthwo.slackr.core.Contributor(me.nodeId, me.name), sources = listOf(me.nodeId)), forNodeId)
    }

    private val _pendingAdds = MutableStateFlow<List<Uri>>(emptyList())
    /** Files to add to Up next (downloads and shared files), picked up by the party screen, which checks each one. */
    val pendingAdds: StateFlow<List<Uri>> = _pendingAdds
    fun queueLater(uris: List<Uri>) = _pendingAdds.update { it + uris }
    fun takePendingAdds(): List<Uri> { var out = emptyList<Uri>(); _pendingAdds.update { out = it; emptyList() }; return out }

    /** Converts a video for everyone, then adds the copy. */
    /** Returns the conversion's id; [onAdded] once the copy is in (true) or couldn't be read (false). */
    fun convertAndAdd(context: Context, p: LocalMedia.Probed, small: Boolean, forNodeId: String? = null, onAdded: (Boolean) -> Unit = {}): String {
        val app = context.applicationContext
        return Converter.enqueue(app, p.item.title, p.uri, small, audio = p.item.isAudio) { file ->
            scope.launch {
                runCatching { LocalMedia.probe(app, Uri.fromFile(file)) }.onSuccess { converted ->
                    add(converted.copy(item = converted.item.copy(title = p.item.title, artist = p.item.artist, album = p.item.album)), forNodeId)
                    onAdded(true)
                }.onFailure { onAdded(false) }
            }
        }
    }

    fun command(action: CmdAction, itemId: String? = null, toIndex: Int? = null, positionMs: Long? = null, loop: Boolean? = null) =
        _party.value?.command(Cmd(action, itemId, toIndex, positionMs, loop))

    // ------------------------------------------------------------------ nearby parties (beacons on this network)

    private var listener: BeaconListener? = null
    private val _nearby = MutableStateFlow<List<FoundParty>>(emptyList())
    val nearby: StateFlow<List<FoundParty>> = _nearby
    private var nearbyJob: Job? = null

    fun startLooking() {
        if (listener != null) return
        val l = BeaconListener()
        listener = l
        scope.launch(Dispatchers.IO) { l.start() }
        nearbyJob = scope.launch { l.found.collect { _nearby.value = it } }
    }

    fun stopLooking() {
        nearbyJob?.cancel()
        listener?.stop()
        listener = null
        _nearby.value = emptyList()
    }

    // ------------------------------------------------------------------ helpers

    /** This phone's address on its current Wi-Fi (or Ethernet), for invites when not running a hotspot. */
    fun lanAddress(): String? = runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback && !it.name.startsWith("rmnet") && !it.name.startsWith("p2p") }
            .sortedBy { if (it.name.startsWith("wlan")) 0 else 1 }
            .flatMap { it.inetAddresses.toList() }
            .firstOrNull { it is Inet4Address && it.isSiteLocalAddress }?.hostAddress
    }.getOrNull()

    private var hostSaver: Job? = null

    /** Rooms this phone hosted or joined, most recent first. */
    private val _rooms = MutableStateFlow<List<Mesh>>(emptyList())
    val rooms: StateFlow<List<Mesh>> = _rooms
    fun refreshRooms() { _rooms.value = savedMeshes().sortedByDescending { maxOf(it.lastUsed, it.created) } }

    /**
     * Asks a party found on this Wi-Fi to let us in (no invite yet). [onCode] gets the two emoji to compare with
     * the host's screen; [onDone] gets null once we're in, or why not. Returns a way to give up.
     */
    fun askToJoin(context: Context, f: io.github.amruthwo.slackr.core.net.FoundParty, onCode: (String) -> Unit, onDone: (String?) -> Unit): () -> Unit {
        val app = context.applicationContext
        val socket = java.net.Socket()
        val cancelled = java.util.concurrent.atomic.AtomicBoolean(false)
        Thread({
            val result = runCatching {
                socket.connect(java.net.InetSocketAddress(f.address, f.beacon.peerPort), 4_000)
                socket.soTimeout = 150_000
                io.github.amruthwo.slackr.core.crypto.Knock.ask(
                    io.github.amruthwo.slackr.core.net.FrameTransport(socket), Me.profile.value,
                    onCode = { c -> main.post { onCode(c) } },
                ).getOrThrow()
            }
            runCatching { socket.close() }
            if (!cancelled.get()) main.post {
                result.onSuccess { a ->
                    join(app, Invite(a.meshId, a.meshKey, a.name, a.ssid, a.passphrase, host = "${f.address}:${f.beacon.peerPort}"))
                    onDone(null)
                }.onFailure { e -> onDone(if (e is java.io.IOException) "Couldn't reach that party." else e.message ?: "Couldn't reach that party.") }
            }
        }, "ask-to-join").start()
        return { cancelled.set(true); runCatching { socket.close() } }
    }

    /**
     * Opens a room from Home. The party may still be going without this phone (it left and someone took over, or
     * another phone reopened it): if it's heard nearby, or reachable through whoever took over, this phone joins it.
     * Only otherwise does a room this phone made start up here again. [onLooking] gets true while it listens.
     */
    fun open(context: Context, m: Mesh, onLooking: (Boolean) -> Unit = {}) {
        val app = context.applicationContext
        val me = Me.profile.value.nodeId
        val listening = listener == null
        startLooking()
        onLooking(true)
        scope.launch {
            val heard = kotlinx.coroutines.withTimeoutOrNull(3_500) {
                _nearby.first { list -> list.any { it.beacon.meshId == m.meshId } }.first { it.beacon.meshId == m.meshId }
            }
            if (listening) stopLooking()
            onLooking(false)
            val heir = m.handedTo
            when {
                heard != null -> join(app, Invite(m.meshId, m.meshKey, m.name, host = "${heard.address}:${heard.beacon.peerPort}"))
                heir?.wifi != null && heir.hotspotHost != null ->
                    join(app, Invite(m.meshId, m.meshKey, m.name, heir.wifi!!.ssid, heir.wifi!!.passphrase, "${heir.hotspotHost}:${heir.peerPort}"))
                m.ownerNodeId == me -> try {
                    host(app, m.name, hotspot = m.wifi != null, reopen = m.copy(handedTo = null))
                } catch (e: PartyBusyException) {
                    android.widget.Toast.makeText(app, e.message, android.widget.Toast.LENGTH_LONG).show()
                }
                else -> rejoin(app, m)
            }
        }
    }

    // ------------------------------------------------------------------ two copies of one party (merging)

    private var copies: BeaconListener? = null
    private var copiesJob: Job? = null

    /**
     * While hosting on a shared Wi-Fi: if another host of this same party is heard (it was reopened elsewhere while
     * this one ran, or the other way round), the two join up. The one with fewer people gives way (ties: by id): its
     * people reconnect to the other host and add back the videos it hasn't got, so the bigger copy's video, position
     * and playlist carry on. A hosted hotspot doesn't merge: its people couldn't reach the other host.
     */
    private fun watchForCopies(app: Context, host: PartyHost, mesh: Mesh) {
        if (mesh.wifi != null) return
        val l = BeaconListener().also { copies = it }
        scope.launch(Dispatchers.IO) { l.start() }
        val me = Me.profile.value.nodeId
        copiesJob = scope.launch {
            l.found.collect { list ->
                val other = list.firstOrNull { it.beacon.meshId == mesh.meshId && it.beacon.host && it.beacon.hostNodeId.isNotEmpty() && it.beacon.hostNodeId != host.me.value.nodeId }
                    ?: return@collect
                val mine = host.roster.value.size
                val theirs = other.beacon.people
                if (theirs < mine || (theirs == mine && other.beacon.hostNodeId > me)) return@collect // they give way
                stopWatchingCopies()
                val carry = host.playlist.value.items.filter { it.contributor.nodeId == host.me.value.nodeId }
                host.moveEveryone(other.address, other.beacon.peerPort, other.beacon.httpPort)
                kotlinx.coroutines.delay(1_500) // let the message reach everyone before this host goes
                if (_party.value !== host) return@collect
                join(app, Invite(mesh.meshId, mesh.meshKey, mesh.name, host = "${other.address}:${other.beacon.peerPort}"))
                (_party.value as? PartyClient)?.carry = carry
            }
        }
    }

    private fun stopWatchingCopies() {
        copiesJob?.cancel(); copiesJob = null
        copies?.stop(); copies = null
    }

    /** Joins a room again from what this phone remembers of its invite. */
    fun rejoin(context: Context, m: Mesh) =
        join(context, Invite(m.meshId, m.meshKey, m.name, m.wifi?.ssid, m.wifi?.passphrase, m.host ?: HOTSPOT_HOST))

    fun forget(context: Context, meshId: String) {
        Prefs.meshesJson = Wire.json.encodeToString(ListSerializer(Mesh.serializer()), savedMeshes().filter { it.meshId != meshId })
        Rooms.delete(context, meshId)
        refreshRooms()
    }

    private fun savedMeshes(): List<Mesh> =
        runCatching { Wire.json.decodeFromString(ListSerializer(Mesh.serializer()), Prefs.meshesJson!!) }.getOrDefault(emptyList())

    private fun saveMesh(m: Mesh) {
        val list = savedMeshes().filter { it.meshId != m.meshId }
        Prefs.meshesJson = Wire.json.encodeToString(ListSerializer(Mesh.serializer()), (listOf(m) + list).take(20))
        refreshRooms()
    }

    /** The key of a party this phone made or joined before, so it can rejoin from the nearby list. */
    fun knownKey(meshId: String): String? = savedMeshes().firstOrNull { it.meshId == meshId }?.meshKey

    /** A suggested party name, like "Friday Films". */
    fun suggestName(): String = Names.random().name
}

/** Hosting failed: another party on this phone has the ports. */
class PartyBusyException : Exception(
    "Another party is already running on this phone, maybe in another copy of ${io.github.amruthwo.slackr.core.Brand.APP_NAME}. End it there first.")

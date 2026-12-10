// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.party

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
        saveMesh(mesh)
        if (wifi != null) Hotspot.start(context, wifi)
        val saved = reopen?.let { Rooms.load(context, it.meshId) }?.copy(mesh = mesh)
        val host = PartyHost(AndroidPlatform(context), me, mesh, wifi = { Hotspot.active() }, restore = saved,
            dmKeys = io.github.amruthwo.slackr.identity.Identity.dmKeys)
        host.start()
        hostSaver = scope.launch(Dispatchers.IO) {
            // Keep the room saved as it goes, so it can be reopened even if the phone dies.
            while (true) { kotlinx.coroutines.delay(30_000); Rooms.save(context, host.snapshot()) }
        }
        _mesh.value = mesh
        _invite.value = Invite(mesh.meshId, mesh.meshKey, mesh.name, wifi?.ssid, wifi?.passphrase,
            host = if (wifi != null) HOTSPOT_HOST else lanAddress())
        begin(context, host)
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
        val client = PartyClient(AndroidPlatform(context), Me.profile.value, host, meshId = invite.meshId.ifBlank { null }, meshKey = invite.meshKey,
            onWifi = { /* Phase 2: the invite already carried it, and Android remembers the suggestion. */ },
            dmKeys = io.github.amruthwo.slackr.identity.Identity.dmKeys)
        client.start()
        begin(context, client)
    }

    // ------------------------------------------------------------------ either

    private fun begin(context: Context, p: Party) {
        val app = context.applicationContext
        player?.release()
        player = SyncedPlayer(app, p)
        _party.value = p
        ChatNotifier.reset()
        jobs = listOf(
            scope.launch { Me.profile.drop(1).collect { p.updateProfile(it) } },
            scope.launch { p.chat.collect { ChatNotifier.onChat(app, p, it) } },
            scope.launch { p.dms.collect { ChatNotifier.onDms(app, p, it) } },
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
        hostSaver?.cancel(); hostSaver = null
        (_party.value as? PartyHost)?.let { h -> runCatching { Rooms.save(context, h.snapshot()) } }
        jobs.forEach { it.cancel() }
        jobs = emptyList()
        player?.release()
        player = null
        _party.value?.stop()
        _party.value = null
        if (_mesh.value?.wifi != null) Hotspot.stop()
        _mesh.value = null
        _invite.value = null
        WifiJoin.release(context)
        Converter.jobs.value.forEach { Converter.cancel(it.id) }
        context.applicationContext.stopService(Intent(context.applicationContext, PartyService::class.java))
    }

    private fun startService(app: Context) =
        ContextCompat.startForegroundService(app, Intent(app, PartyService::class.java))

    // ------------------------------------------------------------------ adding videos

    /** Adds a probed video: this phone serves it from now on. */
    fun add(p: LocalMedia.Probed) {
        val party = _party.value ?: return
        LocalMedia.register(p)
        val me = Me.profile.value
        party.contribute(p.item.copy(contributor = io.github.amruthwo.slackr.core.Contributor(me.nodeId, me.name), sources = listOf(me.nodeId)))
    }

    /** Converts a video for everyone, then adds the copy. */
    fun convertAndAdd(context: Context, p: LocalMedia.Probed, small: Boolean) {
        val app = context.applicationContext
        Converter.enqueue(app, p.item.title, p.uri, small) { file ->
            scope.launch {
                runCatching { LocalMedia.probe(app, Uri.fromFile(file)) }.onSuccess { converted ->
                    add(converted.copy(item = converted.item.copy(title = p.item.title)))
                }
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

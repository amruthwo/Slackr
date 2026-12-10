// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.party

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.net.wifi.WifiManager
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pGroup
import android.net.wifi.p2p.WifiP2pManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import io.github.amruthwo.slackr.Prefs
import io.github.amruthwo.slackr.core.Brand
import io.github.amruthwo.slackr.core.WifiCredentials
import io.github.amruthwo.slackr.core.Words
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The host's own Wi-Fi network (from RTH's CarWifi): a Wi-Fi Direct "autonomous group owner" with a fixed
 * name and passphrase. Apps can't switch on the phone's regular hotspot, but on Android 10+ they can make this,
 * and other phones, iPhones and laptops see it as an ordinary Wi-Fi network. It has no internet.
 *
 * Android insists the name starts with "DIRECT-" and two characters, so it's "DIRECT-sl-Slackr-Maple".
 */
object Hotspot {
    sealed interface State {
        data object Off : State
        data object Starting : State
        /** [local]: a LocalOnlyHotspot (random name, reached at [address]); else a Wi-Fi Direct group at 192.168.49.1. */
        data class On(val credentials: WifiCredentials, val band: String, val clients: Int, val local: Boolean = false, val address: String? = null) : State
        data class Error(val message: String) : State
    }

    private val _state = MutableStateFlow<State>(State.Off)
    val state: StateFlow<State> = _state
    private var manager: WifiP2pManager? = null
    private var channel: WifiP2pManager.Channel? = null
    private var wanted: WifiCredentials? = null
    private var frequency = 0
    private val main = Handler(Looper.getMainLooper())

    /** A new name and passphrase for a new party. */
    fun newCredentials() = WifiCredentials(
        "DIRECT-${Brand.SSID_PREFIX}-${Brand.APP_NAME}-${Words.random().replaceFirstChar { it.uppercase() }}",
        Words.passphrase(),
    )

    fun active(): WifiCredentials? = (_state.value as? State.On)?.credentials

    /**
     * A bridge's own hotspot name and passphrase for one party: the same every time (worked out from the party key and
     * this phone's id), so phones that joined it before rejoin by themselves.
     */
    fun credentialsFor(meshKey: String, nodeId: String): WifiCredentials {
        val mac = javax.crypto.Mac.getInstance("HmacSHA256").apply { init(javax.crypto.spec.SecretKeySpec(meshKey.toByteArray(), "HmacSHA256")) }
        val seed = java.nio.ByteBuffer.wrap(mac.doFinal("slackr bridge wifi $nodeId".toByteArray())).long
        val r = java.util.Random(seed)
        return WifiCredentials(
            "DIRECT-${Brand.SSID_PREFIX}-${Brand.APP_NAME}-${Words.random(r).replaceFirstChar { it.uppercase() }}",
            Words.passphrase(r),
        )
    }

    // ------------------------------------------------------------------ LocalOnlyHotspot (for bridges on a Wi-Fi Direct uplink)

    private var reservation: WifiManager.LocalOnlyHotspotReservation? = null

    /**
     * A bridge whose own uplink is a Wi-Fi Direct group can't make one too: every group owner is 192.168.49.1, so it
     * couldn't reach its parent. A LocalOnlyHotspot gets its own subnet (Android picks the name and passphrase).
     * Needs a phone that can be on Wi-Fi and run a hotspot at once.
     */
    @SuppressLint("MissingPermission")
    fun startLocal(context: Context) {
        val app = context.applicationContext
        if (!hasPermission(app)) { _state.value = State.Error("Allow \"Nearby devices\" for ${Brand.APP_NAME}, then try again."); return }
        val wm = app.getSystemService(Context.WIFI_SERVICE) as WifiManager
        if (Build.VERSION.SDK_INT >= 30 && !wm.isStaApConcurrencySupported) {
            _state.value = State.Error("This phone can't be on the party's Wi-Fi and run its own at the same time."); return
        }
        if (reservation != null) return
        _state.value = State.Starting
        runCatching {
            wm.startLocalOnlyHotspot(object : WifiManager.LocalOnlyHotspotCallback() {
                override fun onStarted(r: WifiManager.LocalOnlyHotspotReservation) {
                    reservation = r
                    val c = if (Build.VERSION.SDK_INT >= 30) {
                        val cfg = r.softApConfiguration
                        val ssid = if (Build.VERSION.SDK_INT >= 33) cfg.wifiSsid?.toString()?.trim('"') else @Suppress("DEPRECATION") cfg.ssid
                        WifiCredentials(ssid.orEmpty(), cfg.passphrase.orEmpty())
                    } else @Suppress("DEPRECATION") r.wifiConfiguration.let { WifiCredentials(it?.SSID?.trim('"').orEmpty(), it?.preSharedKey?.trim('"').orEmpty()) }
                    // Its address shows up a moment after it starts.
                    fun publish(tries: Int) {
                        val addr = localAddress(app)
                        if (addr == null && tries > 0) { main.postDelayed({ publish(tries - 1) }, 500); return }
                        _state.value = State.On(c, "", 0, local = true, address = addr)
                    }
                    publish(10)
                }
                override fun onStopped() { reservation = null; if (_state.value is State.On) _state.value = State.Error("The hotspot stopped.") }
                override fun onFailed(reason: Int) {
                    reservation = null
                    _state.value = State.Error(when (reason) {
                        ERROR_INCOMPATIBLE_MODE -> "Turn off this phone's regular hotspot first."
                        ERROR_TETHERING_DISALLOWED -> "This phone doesn't allow hotspots."
                        else -> "Couldn't start the hotspot (code $reason)."
                    })
                }
            }, main)
        }.onFailure { _state.value = State.Error("Couldn't start the hotspot: ${it.message}") }
    }

    /** The LocalOnlyHotspot's own address: an IPv4 address on this phone that isn't on any network it joined. */
    private fun localAddress(context: Context): String? {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
        @Suppress("DEPRECATION")
        val joined = cm.allNetworks.flatMap { n -> cm.getLinkProperties(n)?.linkAddresses.orEmpty().map { it.address.hostAddress } }.toSet()
        return java.net.NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }
            .filterIsInstance<java.net.Inet4Address>()
            .map { it.hostAddress!! }
            .firstOrNull { it !in joined && !it.startsWith("192.168.49.") && (it.startsWith("192.168.") || it.startsWith("10.") || it.startsWith("172.")) }
    }

    fun permission(): String =
        if (Build.VERSION.SDK_INT >= 33) Manifest.permission.NEARBY_WIFI_DEVICES else Manifest.permission.ACCESS_FINE_LOCATION

    fun hasPermission(context: Context) = ContextCompat.checkSelfPermission(context, permission()) == PackageManager.PERMISSION_GRANTED

    /** [frequencyMhz]: a bridge's uplink channel, to stay on it (the radio needn't hop between two). */
    fun start(context: Context, credentials: WifiCredentials, frequencyMhz: Int = 0) {
        val app = context.applicationContext
        if (!hasPermission(app)) { _state.value = State.Error("Allow \"Nearby devices\" for ${Brand.APP_NAME}, then try again."); return }
        val wm = app.getSystemService(Context.WIFI_SERVICE) as WifiManager
        if (!wm.isWifiEnabled) { _state.value = State.Error("Turn on Wi-Fi first. It doesn't need to be connected to anything."); return }
        if ((_state.value is State.On || _state.value == State.Starting) && wanted == credentials) return
        wanted = credentials
        frequency = frequencyMhz
        _state.value = State.Starting
        val mgr = manager ?: (app.getSystemService(Context.WIFI_P2P_SERVICE) as WifiP2pManager).also { manager = it }
        val ch = channel ?: mgr.initialize(app, Looper.getMainLooper()) {
            channel = null
            _state.value = State.Error("Wi-Fi Direct stopped. Try starting the hotspot again.")
        }.also { channel = it }
        // Remove any leftover group (ours or another app's) first.
        mgr.removeGroup(ch, object : WifiP2pManager.ActionListener {
            override fun onSuccess() = create(mgr, ch, credentials, preferred = true)
            override fun onFailure(reason: Int) = create(mgr, ch, credentials, preferred = true)
        })
    }

    @SuppressLint("MissingPermission")
    private fun create(mgr: WifiP2pManager, ch: WifiP2pManager.Channel, c: WifiCredentials, preferred: Boolean) {
        val band = when {
            !preferred -> WifiP2pConfig.GROUP_OWNER_BAND_AUTO
            Prefs.hotspot5Ghz -> WifiP2pConfig.GROUP_OWNER_BAND_5GHZ
            else -> WifiP2pConfig.GROUP_OWNER_BAND_2GHZ
        }
        val config = WifiP2pConfig.Builder()
            .setNetworkName(c.ssid)
            .setPassphrase(c.passphrase)
            .apply { if (preferred && frequency > 0) setGroupOperatingFrequency(frequency) else setGroupOperatingBand(band) }
            .enablePersistentMode(false)
            .build()
        mgr.createGroup(ch, config, object : WifiP2pManager.ActionListener {
            override fun onSuccess() { main.postDelayed({ refresh() }, 800) }
            override fun onFailure(reason: Int) {
                // No 5 GHz here (or it's busy): let Android pick the band.
                if (preferred) create(mgr, ch, c, preferred = false)
                else _state.value = State.Error("Couldn't start the hotspot (${reasonText(reason)}).")
            }
        })
    }

    /** Re-reads the group (also updates how many devices are connected). */
    @SuppressLint("MissingPermission")
    fun refresh() {
        val mgr = manager ?: return
        val ch = channel ?: return
        if (reservation != null) return // a LocalOnlyHotspot: nothing to re-read
        mgr.requestGroupInfo(ch) { g: WifiP2pGroup? ->
            if (g == null) {
                if (_state.value is State.On) _state.value = State.Error("The hotspot stopped. Start it again from the invite sheet.")
                return@requestGroupInfo
            }
            val band = when (g.frequency) {
                in 2400..2500 -> "2.4 GHz"
                in 4900..5900 -> "5 GHz"
                in 5901..7200 -> "6 GHz"
                else -> ""
            }
            _state.value = State.On(WifiCredentials(g.networkName ?: wanted?.ssid.orEmpty(), g.passphrase ?: wanted?.passphrase.orEmpty()), band, g.clientList.size)
        }
    }

    fun stop() {
        reservation?.let { runCatching { it.close() }; reservation = null; _state.value = State.Off }
        wanted = null
        val mgr = manager ?: return
        val ch = channel ?: return
        mgr.removeGroup(ch, null)
        _state.value = State.Off
    }

    private fun reasonText(r: Int) = when (r) {
        WifiP2pManager.P2P_UNSUPPORTED -> "this phone doesn't support Wi-Fi Direct"
        WifiP2pManager.BUSY -> "Wi-Fi is busy; try again"
        WifiP2pManager.ERROR -> "internal error"
        else -> "code $r"
    }
}

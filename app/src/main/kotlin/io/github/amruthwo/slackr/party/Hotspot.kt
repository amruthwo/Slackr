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
        data class On(val credentials: WifiCredentials, val band: String, val clients: Int) : State
        data class Error(val message: String) : State
    }

    private val _state = MutableStateFlow<State>(State.Off)
    val state: StateFlow<State> = _state
    private var manager: WifiP2pManager? = null
    private var channel: WifiP2pManager.Channel? = null
    private var wanted: WifiCredentials? = null
    private val main = Handler(Looper.getMainLooper())

    /** A new name and passphrase for a new party. */
    fun newCredentials() = WifiCredentials(
        "DIRECT-${Brand.SSID_PREFIX}-${Brand.APP_NAME}-${Words.random().replaceFirstChar { it.uppercase() }}",
        Words.passphrase(),
    )

    fun active(): WifiCredentials? = (_state.value as? State.On)?.credentials

    fun permission(): String =
        if (Build.VERSION.SDK_INT >= 33) Manifest.permission.NEARBY_WIFI_DEVICES else Manifest.permission.ACCESS_FINE_LOCATION

    fun hasPermission(context: Context) = ContextCompat.checkSelfPermission(context, permission()) == PackageManager.PERMISSION_GRANTED

    fun start(context: Context, credentials: WifiCredentials) {
        val app = context.applicationContext
        if (!hasPermission(app)) { _state.value = State.Error("Allow \"Nearby devices\" for ${Brand.APP_NAME}, then try again."); return }
        val wm = app.getSystemService(Context.WIFI_SERVICE) as WifiManager
        if (!wm.isWifiEnabled) { _state.value = State.Error("Turn on Wi-Fi first. It doesn't need to be connected to anything."); return }
        if ((_state.value is State.On || _state.value == State.Starting) && wanted == credentials) return
        wanted = credentials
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
            .setGroupOperatingBand(band)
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

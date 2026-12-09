// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.party

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSpecifier
import android.net.wifi.WifiNetworkSuggestion
import io.github.amruthwo.slackr.core.WifiCredentials
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Joins a host's hotspot from an invite (SPEC §3.4). Android shows its own "Connect to …?" prompt; once the
 * phone is on that network the app talks over it, and the network is also suggested so the phone can rejoin it
 * by itself next time.
 */
object WifiJoin {
    sealed interface State {
        data object Idle : State
        data class Connecting(val ssid: String) : State
        data class Connected(val ssid: String) : State
        data class Failed(val ssid: String) : State
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state
    private var callback: ConnectivityManager.NetworkCallback? = null

    /** True if this phone is already on [ssid] (then there's nothing to do). */
    @Suppress("DEPRECATION")
    fun isOn(context: Context, ssid: String): Boolean {
        val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        return wm.connectionInfo?.ssid?.trim('"') == ssid
    }

    fun connect(context: Context, c: WifiCredentials, onConnected: () -> Unit) {
        val app = context.applicationContext
        val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        release(app)
        _state.value = State.Connecting(c.ssid)
        runCatching {
            val wm = app.getSystemService(Context.WIFI_SERVICE) as WifiManager
            val suggestion = WifiNetworkSuggestion.Builder().setSsid(c.ssid).setWpa2Passphrase(c.passphrase).build()
            wm.addNetworkSuggestions(listOf(suggestion))
        }
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .setNetworkSpecifier(WifiNetworkSpecifier.Builder().setSsid(c.ssid).setWpa2Passphrase(c.passphrase).build())
            .build()
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                // The party has no internet: send this app's traffic over it anyway.
                cm.bindProcessToNetwork(network)
                _state.value = State.Connected(c.ssid)
                onConnected()
            }
            override fun onUnavailable() { _state.value = State.Failed(c.ssid) }
            override fun onLost(network: Network) {
                cm.bindProcessToNetwork(null)
                _state.value = State.Connecting(c.ssid)
            }
        }
        callback = cb
        cm.requestNetwork(request, cb, 60_000)
    }

    fun release(context: Context) {
        val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        callback?.let { runCatching { cm.unregisterNetworkCallback(it) } }
        callback = null
        cm.bindProcessToNetwork(null)
        _state.value = State.Idle
    }
}

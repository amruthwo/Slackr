// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.share

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.work.Constraints
import androidx.work.NetworkType
import io.github.amruthwo.slackr.Prefs

/**
 * Whether Slackr may use the internet right now. Parties never need it (they run on the local Wi-Fi or hotspot);
 * this is for what reaches out: downloads from links, podcasts, update checks and yt-dlp updates. Both are the
 * user's choice in Settings, Online: online features at all, and whether they may use mobile data.
 */
object Net {
    /** Why not, in words, or null if it's fine. */
    fun blocked(context: Context): String? {
        if (!Prefs.online.value) return "Online features are off. Turn them on in Settings, Online."
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val caps = cm.activeNetwork?.let { cm.getNetworkCapabilities(it) }
        if (caps == null || !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return "No internet connection right now."
        val metered = !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        if (metered && !Prefs.mobileData.value) return "You're on mobile data, which Slackr doesn't use (Settings, Online). Waiting for Wi-Fi."
        return null
    }

    /** For background work (downloads): run only on Wi-Fi unless mobile data is allowed. */
    fun constraints(): Constraints = Constraints.Builder()
        .setRequiredNetworkType(if (Prefs.mobileData.value) NetworkType.CONNECTED else NetworkType.UNMETERED)
        .build()
}

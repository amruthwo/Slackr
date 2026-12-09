// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.party

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat

/** The runtime permissions a watch party needs. */
object PartyPermissions {
    /** Android 17+ blocks the local network for apps that target it, unless the user allows "Nearby devices". */
    const val LOCAL_NETWORK = "android.permission.ACCESS_LOCAL_NETWORK"

    /** What to ask for before hosting ([hotspot]: making a Wi-Fi Direct group) or joining. */
    fun needed(context: Context, hotspot: Boolean): List<String> = buildList {
        if (Build.VERSION.SDK_INT >= 37) add(LOCAL_NETWORK)
        if (hotspot) add(Hotspot.permission())
        if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
    }.filterNot { granted(context, it) }.distinct()

    fun granted(context: Context, permission: String) =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    /** False when Android will keep other devices from reaching this one (or this one from reaching them). */
    fun hasLocalNetwork(context: Context) = Build.VERSION.SDK_INT < 37 || granted(context, LOCAL_NETWORK)
}

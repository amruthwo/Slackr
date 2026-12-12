// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import io.github.amruthwo.slackr.core.ProfileColor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** Small persistent settings. Everything here stays on this device (backups are off). */
object Prefs {
    private lateinit var sp: SharedPreferences

    fun init(context: Context) {
        sp = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
        _themeMode.value = sp.getString("themeMode", null)
            ?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: ThemeMode.SYSTEM
        _showStats.value = sp.getBoolean("showStats", false)
        _showBursts.value = sp.getBoolean("showBursts", true)
        _pip.value = sp.getBoolean("pip", true)
        _online.value = sp.getBoolean("online", true)
        _mobileData.value = sp.getBoolean("mobileData", false)
        _reduceMotion.value = sp.getBoolean("reduceMotion", false)
    }

    private val _themeMode = MutableStateFlow(ThemeMode.SYSTEM)
    val themeMode: StateFlow<ThemeMode> = _themeMode
    fun setThemeMode(mode: ThemeMode) {
        sp.edit { putString("themeMode", mode.name) }
        _themeMode.value = mode
    }

    /** The welcome tour has been seen (or skipped). */
    var tourSeen: Boolean
        get() = sp.getBoolean("tourSeen", false)
        set(v) = sp.edit { putBoolean("tourSeen", v) }

    /** The first-run profile sheet has been saved. */
    var profileSetUp: Boolean
        get() = sp.getBoolean("profileSetUp", false)
        set(v) = sp.edit { putBoolean("profileSetUp", v) }

    var profileName: String?
        get() = sp.getString("profileName", null)
        set(v) = sp.edit { putString("profileName", v) }

    var profileEmoji: String?
        get() = sp.getString("profileEmoji", null)
        set(v) = sp.edit { putString("profileEmoji", v) }

    var profileColor: ProfileColor?
        get() = sp.getString("profileColor", null)?.let { runCatching { ProfileColor.valueOf(it) }.getOrNull() }
        set(v) = sp.edit { putString("profileColor", v?.name) }

    var photoHash: String?
        get() = sp.getString("photoHash", null)
        set(v) = sp.edit { putString("photoHash", v) }

    /** Learned delay between play() and sound, ms (SyncedPlayer). */
    /**
     * Sound offset, ms: positive plays this phone's sound earlier (for a speaker or headphones that add delay, which
     * no measurement here can see), negative later. Set by ear in Settings.
     */
    var audioOffsetMs: Int
        get() = sp.getInt("audioOffsetMs", 0)
        set(v) = sp.edit { putInt("audioOffsetMs", v.coerceIn(-300, 300)) }

    var startLatencyMs: Float
        get() = sp.getFloat("startLatencyMs", 80f)
        set(v) = sp.edit { putFloat("startLatencyMs", v) }

    /** Host the hotspot on 5 GHz (faster; some old phones can't see it). */
    var hotspot5Ghz: Boolean
        get() = sp.getBoolean("hotspot5Ghz", true)
        set(v) = sp.edit { putBoolean("hotspot5Ghz", v) }

    /** Show the stats-for-nerds overlay on the video (Settings, or hold the video for 5 seconds). */
    private val _showStats = MutableStateFlow(false)
    val showStats: StateFlow<Boolean> = _showStats
    fun setShowStats(on: Boolean) {
        sp.edit { putBoolean("showStats", on) }
        _showStats.value = on
    }

    /** Float everyone's live reactions over the video. */
    private val _showBursts = MutableStateFlow(true)
    val showBursts: StateFlow<Boolean> = _showBursts
    fun setShowBursts(on: Boolean) {
        sp.edit { putBoolean("showBursts", on) }
        _showBursts.value = on
    }

    /** Keep watching in a small window when you leave the app mid-video (picture-in-picture). */
    /** Online features (downloads from links, podcasts, update checks); parties never need the internet. */
    private val _online = MutableStateFlow(true)
    val online: StateFlow<Boolean> = _online
    fun setOnline(on: Boolean) { sp.edit { putBoolean("online", on) }; _online.value = on }

    /** Whether online features may use mobile data (off: Wi-Fi only, and downloads wait for it). */
    private val _mobileData = MutableStateFlow(false)
    val mobileData: StateFlow<Boolean> = _mobileData
    fun setMobileData(on: Boolean) { sp.edit { putBoolean("mobileData", on) }; _mobileData.value = on }

    private val _pip = MutableStateFlow(true)
    val pip: StateFlow<Boolean> = _pip
    fun setPip(on: Boolean) {
        sp.edit { putBoolean("pip", on) }
        _pip.value = on
    }

    /** Fewer animations, whatever the system says (the system's "Remove animations" works too). */
    /** Where downloads and shared videos are kept (a folder under the phone's shared storage). */
    var videoFolder: String
        get() = sp.getString("videoFolder", null) ?: "Movies/Slackr"
        set(v) = sp.edit { putString("videoFolder", v) }
    /** Where downloaded and shared sound is kept. */
    var audioFolder: String
        get() = sp.getString("audioFolder", null) ?: "Music/Slackr"
        set(v) = sp.edit { putString("audioFolder", v) }
    /** The most the cache of others' videos may take, in GB. */
    var cacheGb: Int
        get() = sp.getInt("cacheGb", 2)
        set(v) = sp.edit { putInt("cacheGb", v) }

    private val _reduceMotion = MutableStateFlow(false)
    val reduceMotion: StateFlow<Boolean> = _reduceMotion
    fun setReduceMotion(on: Boolean) {
        sp.edit { putBoolean("reduceMotion", on) }
        _reduceMotion.value = on
    }

    /** The party this phone was in when the app last closed or lost it (not left on purpose): rejoined when heard nearby. */
    var lastParty: String?
        get() = sp.getString("lastParty", null)
        set(v) = sp.edit { putString("lastParty", v) }

    /** The parties this phone made, as JSON (each keeps its hotspot name and passphrase). */
    var meshesJson: String?
        get() = sp.getString("meshes", null)
        set(v) = sp.edit { putString("meshes", v) }
}

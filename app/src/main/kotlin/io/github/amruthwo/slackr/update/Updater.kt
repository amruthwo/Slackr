// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import io.github.amruthwo.slackr.BuildConfig
import io.github.amruthwo.slackr.core.Brand
import io.github.amruthwo.slackr.core.PeerBuild
import io.github.amruthwo.slackr.core.Ports
import io.github.amruthwo.slackr.core.ReleaseAssets
import io.github.amruthwo.slackr.core.Versions
import io.github.amruthwo.slackr.core.Wire
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Self-updates from GitHub releases, or from a nearby peer's own APK (no internet needed). Only APKs signed
 * with the same key as the installed app can update it; Android enforces that.
 */
object Updater {
    const val REPO = Brand.GITHUB_REPO
    const val RELEASES_URL = "https://github.com/$REPO/releases"
    private const val USER_AGENT = "${Brand.APP_NAME}-Updater"

    data class Release(val version: String, val notes: String, val apkUrl: String, val pageUrl: String)

    @Serializable private data class GhAsset(val name: String, val browser_download_url: String)
    @Serializable private data class GhRelease(
        val tag_name: String, val body: String? = null, val html_url: String,
        val draft: Boolean = false, val prerelease: Boolean = false, val assets: List<GhAsset> = emptyList(),
    )

    private val supportedAbis: List<String> get() = Build.SUPPORTED_ABIS.toList()

    /** This build, as `/version` will describe it to peers (served from Phase 2). */
    fun thisBuild(context: Context) = PeerBuild(
        applicationId = context.packageName,
        versionName = BuildConfig.VERSION_NAME,
        versionCode = BuildConfig.VERSION_CODE,
        flavor = BuildConfig.FLAVOR,
        // A full APK is per-CPU: the one installed here is for this phone's main CPU type.
        abis = if (BuildConfig.FLAVOR == "full") supportedAbis.take(1) else emptyList(),
    )

    /** Returns the latest release if it is newer than this build and has an APK for it, else null. */
    suspend fun checkGitHub(): Release? = withContext(Dispatchers.IO) {
        val conn = open(URL("https://api.github.com/repos/$REPO/releases/latest"), 15_000)
        conn.setRequestProperty("Accept", "application/vnd.github+json")
        try {
            if (conn.responseCode == 404) return@withContext null // no releases yet
            if (conn.responseCode !in 200..299) error("GitHub said HTTP ${conn.responseCode}")
            val rel = Wire.json.decodeFromString(GhRelease.serializer(), conn.inputStream.bufferedReader().readText())
            if (!Versions.isNewer(rel.tag_name, BuildConfig.VERSION_NAME)) return@withContext null
            val name = ReleaseAssets.pick(rel.assets.map { it.name }, BuildConfig.FLAVOR, supportedAbis)
                ?: return@withContext null
            val apk = rel.assets.first { it.name == name }
            Release(rel.tag_name.removePrefix("v"), rel.body.orEmpty(), apk.browser_download_url, rel.html_url)
        } finally {
            conn.disconnect()
        }
    }

    /** Asks a peer what it runs; returns it if it can update this phone. */
    suspend fun checkPeer(context: Context, host: String): PeerBuild? = withContext(Dispatchers.IO) {
        val conn = open(URL("http://$host:${Ports.HTTP}/version"), 5_000)
        try {
            if (conn.responseCode !in 200..299) return@withContext null
            val peer = Wire.json.decodeFromString(PeerBuild.serializer(), conn.inputStream.bufferedReader().readText())
            peer.takeIf { it.canUpdate(context.packageName, BuildConfig.VERSION_NAME, supportedAbis) }
        } finally {
            conn.disconnect()
        }
    }

    fun peerApkUrl(host: String) = "http://$host:${Ports.HTTP}/apk"

    private fun open(url: URL, readTimeout: Int) = (url.openConnection() as HttpURLConnection).apply {
        instanceFollowRedirects = false
        setRequestProperty("User-Agent", USER_AGENT)
        connectTimeout = 10_000
        this.readTimeout = readTimeout
    }

    /** Downloads an APK into the cache, reporting progress 0..1. */
    suspend fun download(context: Context, url: String, onProgress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val out = File(dir, "${Brand.SLUG}-update.apk")
        // Follow redirects by hand: GitHub sends release downloads to another host.
        var current = URL(url)
        var conn: HttpURLConnection
        var hops = 0
        while (true) {
            conn = open(current, 30_000)
            val code = conn.responseCode
            if (code !in 300..399) break
            val loc = conn.getHeaderField("Location") ?: break
            conn.disconnect()
            if (++hops > 5) error("too many redirects")
            current = URL(current, loc)
        }
        try {
            if (conn.responseCode !in 200..299) error("HTTP ${conn.responseCode}")
            val total = conn.contentLengthLong
            conn.inputStream.use { inp ->
                out.outputStream().use { o ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        val n = inp.read(buf)
                        if (n < 0) break
                        o.write(buf, 0, n)
                        done += n
                        if (total > 0) onProgress(done.toFloat() / total)
                    }
                }
            }
        } finally {
            conn.disconnect()
        }
        out
    }

    /** True if the system will let us launch the installer (Android asks the user once). */
    fun canInstall(context: Context): Boolean = context.packageManager.canRequestPackageInstalls()

    fun openInstallPermissionSettings(context: Context) {
        context.startActivity(
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    fun install(context: Context, apk: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", apk)
        @Suppress("DEPRECATION")
        val intent = Intent(Intent.ACTION_INSTALL_PACKAGE)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }
}

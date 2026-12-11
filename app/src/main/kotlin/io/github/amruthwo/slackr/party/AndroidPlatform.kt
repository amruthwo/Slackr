// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.party

import android.content.Context
import android.os.SystemClock
import android.util.Log
import io.github.amruthwo.slackr.BuildConfig
import io.github.amruthwo.slackr.core.PeerBuild
import io.github.amruthwo.slackr.core.net.CachePolicy
import io.github.amruthwo.slackr.core.net.Source
import io.github.amruthwo.slackr.core.party.Platform
import io.github.amruthwo.slackr.update.Updater
import java.io.File
import java.io.FileInputStream

/** The party's view of this phone: its clock, its videos, the web client and its own APK. */
class AndroidPlatform(context: Context) : Platform {
    private val app = context.applicationContext

    override fun nowNs() = SystemClock.elapsedRealtimeNanos()
    override fun localMedia(contentHash: String) = LocalMedia.source(contentHash)
    override fun thumbnail(contentHash: String) = LocalMedia.thumbnail(contentHash)

    /** Assets are compressed in the APK, so they're read whole (they're small). */
    override fun webAsset(path: String): Source? = runCatching {
        Source.bytes(app.assets.open("web/$path").use { it.readBytes() }, "")
    }.getOrNull()

    override fun apk(): Source? {
        val f = File(app.applicationInfo.sourceDir)
        if (!f.isFile) return null
        return Source(f.length(), "application/vnd.android.package-archive", CachePolicy.NEVER) { off ->
            FileInputStream(f).also { it.channel.position(off) }
        }
    }

    override val build: PeerBuild = Updater.thisBuild(app)
    override val fullFlavor = BuildConfig.FLAVOR == "full"
    override val webAdds by lazy { io.github.amruthwo.slackr.share.BrowserAdds(app) }
    override fun log(text: String) { Log.i("Party", text) }
    override val relayCache get() = cache(app)

    companion object {
        @Volatile private var shared: io.github.amruthwo.slackr.core.net.RelayCache? = null
        /** The videos this phone passes on or plays from others (SPEC §6.2): 2 GB unless changed in Settings, least recently used go first. */
        fun cache(app: Context) = shared ?: synchronized(this) {
            shared ?: io.github.amruthwo.slackr.core.net.RelayCache(java.io.File(app.cacheDir, "relay"),
                io.github.amruthwo.slackr.Prefs.cacheGb.toLong() shl 30) { Log.i("Party", it) }.also { shared = it }
        }
    }
}

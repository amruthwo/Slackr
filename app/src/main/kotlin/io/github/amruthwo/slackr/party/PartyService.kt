// SPDX-License-Identifier: GPL-3.0-or-later
@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
package io.github.amruthwo.slackr.party

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import io.github.amruthwo.slackr.MainActivity
import io.github.amruthwo.slackr.R
import io.github.amruthwo.slackr.core.Brand
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

/**
 * Keeps the party going while the screen is off or another app is open: a foreground service with a
 * notification, a Wi-Fi lock (so the radio doesn't doze and add lag) and a partial wake lock.
 */
class PartyService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var wifiLock: WifiManager.WifiLock? = null
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Watch party", NotificationManager.IMPORTANCE_LOW).apply {
            description = "Shown while you're in a watch party"
            setShowBadge(false)
        })
        ServiceCompat.startForeground(this, ID, build("Starting…"), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        @Suppress("DEPRECATION")
        wifiLock = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_LOW_LATENCY, "${Brand.SLUG}:party").apply { acquire() }
        wakeLock = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "${Brand.SLUG}:party").apply { acquire(12 * 60 * 60 * 1000L) }
        scope.launch {
            @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
            Parties.party.flatMapLatest { p ->
                MediaControls.follow(this@PartyService) { Parties.leave(this@PartyService) }
                if (p == null) flowOf("Joining…" to false)
                // Just the head count: the roster itself changes every couple of seconds (everyone's sync numbers).
                else combine(p.mesh, p.roster.map { it.size }.distinctUntilChanged(), p.status, p.state.map { it.itemId != null }.distinctUntilChanged()) { m, n, s, playing ->
                    val who = "$n ${if (n == 1) "person" else "people"}"
                    "${m?.name ?: "Watch party"} · ${if (s.name == "CONNECTED") who else s.name.lowercase().replaceFirstChar { it.uppercase() }}" to playing
                }
            }.distinctUntilChanged().combine(MediaControls.changed) { a, _ -> a }.collectLatest { (text, playing) ->
                nm.notify(ID, build(text, playing))
                // The cover art arrives a moment after the track (the session loads it): post again to show it.
                if (playing) { kotlinx.coroutines.delay(2_500); nm.notify(ID, build(text, playing)) }
            }
        }
        scope.launch {
            combine(LocalAudio.muted, LocalAudio.quiet) { a, b -> a || b != null }.distinctUntilChanged().collect { MediaControls.refreshButtons() }
        }
    }

    /** Swiped away from recent apps: that's closing Slackr, so leave the party (playing on unseen would be a surprise). */
    override fun onTaskRemoved(rootIntent: Intent?) {
        Parties.leave(this)
        stopSelf()
        super.onTaskRemoved(rootIntent)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_LEAVE) Parties.leave(this)
        return START_NOT_STICKY
    }

    /** While something's on, it's a media notification: what's playing, with controls (and on the lock screen). */
    private fun build(text: String, playing: Boolean = false): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val leave = PendingIntent.getService(this, 1, Intent(this, PartyService::class.java).setAction(ACTION_LEAVE), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(text)
            .setContentIntent(open)
            .setOngoing(true)
            .setSilent(true)
            .addAction(0, if (Parties.party.value?.isHost == true) "End party" else "Leave", leave)
            .apply {
                val session = MediaControls.session
                if (playing && session != null) {
                    setSubText(text)
                    setStyle(androidx.media3.session.MediaStyleNotificationHelper.MediaStyle(session))
                }
            }
            .build()
    }

    override fun onDestroy() {
        scope.cancel()
        MediaControls.release()
        wifiLock?.takeIf { it.isHeld }?.release()
        wakeLock?.takeIf { it.isHeld }?.release()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "party"
        private const val ID = 1
        private const val ACTION_LEAVE = "leave"
    }
}

// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.party

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.content.ContextCompat
import io.github.amruthwo.slackr.MainActivity
import io.github.amruthwo.slackr.R
import io.github.amruthwo.slackr.core.Chat
import io.github.amruthwo.slackr.core.ChatMsg
import io.github.amruthwo.slackr.core.party.Party

/**
 * Chat while the app isn't on screen: one conversation notification per party with the messages you haven't
 * seen. It makes a sound for the first message and for anything that @mentions you; the rest update quietly.
 */
object ChatNotifier {
    private const val CHANNEL = "chat"
    private const val ID = 2
    private const val DM_CHANNEL = "dm"
    private const val DM_ID_BASE = 1_000
    @Volatile private var foreground = false
    private var lastSeq = 0L
    private var joinedAt = 0L
    private val unseen = mutableListOf<ChatMsg>()

    fun foreground(context: Context, on: Boolean) {
        foreground = on
        if (on) {
            synchronized(unseen) { unseen.clear() }
            NotificationManagerCompat.from(context).let { nm -> nm.cancel(ID); synchronized(dmPosted) { dmPosted.forEach(nm::cancel); dmPosted.clear() } }
        }
    }

    /** Called on the main thread whenever the room changes. */
    fun onChat(context: Context, party: Party, messages: List<ChatMsg>) {
        val newest = messages.lastOrNull()?.seq ?: 0
        // The history that arrives just after joining isn't news.
        if (System.currentTimeMillis() - joinedAt < 3_000 && lastSeq == 0L) { lastSeq = newest; return }
        val me = party.me.value
        val fresh = messages.filter { it.seq > lastSeq && !it.deleted && !it.system && it.author != me.nodeId }
        lastSeq = maxOf(lastSeq, newest)
        if (fresh.isEmpty() || foreground) return
        val mention = fresh.any { Chat.mentions(it.text, me.name) }
        val list = synchronized(unseen) { unseen += fresh; while (unseen.size > 8) unseen.removeAt(0); unseen.toList() }
        post(context, party, list, alert = mention || list.size == fresh.size)
    }

    private val dmSeen = HashSet<String>()
    private val dmPosted = HashSet<Int>()

    /** Private messages: one notification per person, and each new one makes a sound. */
    fun onDms(context: Context, party: Party, dms: List<io.github.amruthwo.slackr.core.DmMsg>) {
        val fresh = dms.filter { !it.mine && dmSeen.add(it.msgId) }
        if (fresh.isEmpty() || foreground) return
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(DM_CHANNEL, "Private messages", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Private messages in a watch party while Slackr is in the background"
        })
        val me = Person.Builder().setName("You").setKey(party.me.value.nodeId).build()
        fresh.map { it.peer }.distinct().forEach { peer ->
            val name = party.roster.value.firstOrNull { it.profile.nodeId == peer }?.profile?.name ?: "Someone"
            val who = Person.Builder().setName(name).setKey(peer).build()
            val style = NotificationCompat.MessagingStyle(me).setConversationTitle("🔒 $name")
            dms.filter { it.peer == peer }.takeLast(6).forEach { m -> style.addMessage(m.text, m.atMs, if (m.mine) me else who) }
            val open = PendingIntent.getActivity(context, 4, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE)
            val id = DM_ID_BASE + (peer.hashCode() and 0xfff)
            synchronized(dmPosted) { dmPosted += id }
            nm.notify(id, NotificationCompat.Builder(context, DM_CHANNEL)
                .setSmallIcon(R.drawable.ic_notification).setStyle(style).setContentIntent(open).setAutoCancel(true)
                .setCategory(NotificationCompat.CATEGORY_MESSAGE).build())
        }
    }

    /** A new party: start counting from what's already there. */
    fun reset() {
        synchronized(dmSeen) { dmSeen.clear() }
        lastSeq = 0L
        joinedAt = System.currentTimeMillis()
        synchronized(unseen) { unseen.clear() }
    }

    private fun post(context: Context, party: Party, list: List<ChatMsg>, alert: Boolean) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Chat messages", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "Messages in a watch party while Slackr is in the background"
        })
        val me = Person.Builder().setName("You").setKey(party.me.value.nodeId).build()
        val style = NotificationCompat.MessagingStyle(me).setConversationTitle(party.mesh.value?.name ?: "Watch party").setGroupConversation(true)
        list.forEach { m ->
            val who = Person.Builder().setName(m.authorName).setKey(m.author).build()
            style.addMessage(m.text.ifEmpty { if (m.image != null) "📷 Picture" else if (m.ask != null) "Can someone download ${m.ask!!.title.ifEmpty { "this link" }}?" else "" }, m.sentAtMs, who)
        }
        val open = PendingIntent.getActivity(context, 3, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setStyle(style)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setOnlyAlertOnce(!alert)
            .build()
        if (alert) nm.cancel(ID)
        nm.notify(ID, n)
    }
}

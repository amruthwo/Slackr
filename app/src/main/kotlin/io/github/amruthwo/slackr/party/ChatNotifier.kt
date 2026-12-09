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
    @Volatile private var foreground = false
    private var lastSeq = 0L
    private var joinedAt = 0L
    private val unseen = mutableListOf<ChatMsg>()

    fun foreground(context: Context, on: Boolean) {
        foreground = on
        if (on) {
            synchronized(unseen) { unseen.clear() }
            NotificationManagerCompat.from(context).cancel(ID)
        }
    }

    /** Called on the main thread whenever the room changes. */
    fun onChat(context: Context, party: Party, messages: List<ChatMsg>) {
        val newest = messages.lastOrNull()?.seq ?: 0
        // The history that arrives just after joining isn't news.
        if (System.currentTimeMillis() - joinedAt < 3_000 && lastSeq == 0L) { lastSeq = newest; return }
        val me = party.me.value
        val fresh = messages.filter { it.seq > lastSeq && !it.deleted && it.author != me.nodeId }
        lastSeq = maxOf(lastSeq, newest)
        if (fresh.isEmpty() || foreground) return
        val mention = fresh.any { Chat.mentions(it.text, me.name) }
        val list = synchronized(unseen) { unseen += fresh; while (unseen.size > 8) unseen.removeAt(0); unseen.toList() }
        post(context, party, list, alert = mention || list.size == fresh.size)
    }

    /** A new party: start counting from what's already there. */
    fun reset() {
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
            style.addMessage(m.text.ifEmpty { if (m.image != null) "📷 Picture" else "" }, m.sentAtMs, who)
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

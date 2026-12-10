// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.ui

import androidx.compose.ui.graphics.luminance
import io.github.amruthwo.slackr.R
import androidx.compose.material3.ButtonDefaults
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.aspectRatio
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Android's battery optimization can stop a party (or the phone hosting it) partway through. */
object BatteryOptimization {
    fun isOff(context: Context): Boolean =
        (context.getSystemService(Context.POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(context.packageName)

    /** Android's own "Let app always run in background?" prompt, or the settings list if that's missing. */
    fun ask(context: Context) {
        try {
            context.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}")))
        } catch (e: ActivityNotFoundException) {
            runCatching { context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
        }
    }
}

/** Whether battery optimization is off, re-read every second (the answer comes back from another screen). */
@Composable
fun batteryOptimizationOff(): Boolean {
    val context = LocalContext.current
    var off by remember { mutableStateOf(BatteryOptimization.isOff(context)) }
    LaunchedEffect(Unit) { while (true) { off = BatteryOptimization.isOff(context); delay(1_000) } }
    return off
}

/** For settings screens: shown only while Android may still put the app to sleep. */
@Composable
fun BatteryReminder(text: String) {
    val context = LocalContext.current
    if (batteryOptimizationOff()) return
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("🔋 Battery saver may stop ${io.github.amruthwo.slackr.core.Brand.APP_NAME}", style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onErrorContainer)
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onErrorContainer)
            Button({ BatteryOptimization.ask(context) }) { Text("Allow running in the background") }
        }
    }
}

/** One tour card: a screenshot ([image], cropped and highlighted) when there is one, else a big [emoji]. */
data class TourPage(val emoji: String, val title: String, val text: String, val image: Int? = null, val imageDark: Int? = null, val battery: Boolean = false)

private val app = io.github.amruthwo.slackr.core.Brand.APP_NAME

/** The welcome tour, after the first profile and again from Settings. */
val welcomeTour = listOf(
    TourPage("👋", "Welcome to $app",
        "Watch videos together, in sync, with the people around you: no internet and no accounts. Here's a quick look around.",
        image = R.drawable.tour_welcome, imageDark = R.drawable.tour_welcome_dark),
    TourPage("🎉", "Start or join",
        "Start makes a party, on its own hotspot or on the Wi-Fi you're on. Others scan its QR code; iPhones and laptops " +
            "scan the other code and watch in the browser. On the same Wi-Fi you can also ask to join, and the host lets you in.",
        image = R.drawable.tour_join, imageDark = R.drawable.tour_join_dark),
    TourPage("🎬", "Up next",
        "Everyone adds videos from their Library tab (folders and videos on their phone), and they play from that phone. " +
            "In Up next, tap one to play it now, swipe right to play it next, swipe left to remove it, and drag the handle to reorder.",
        image = R.drawable.tour_upnext, imageDark = R.drawable.tour_upnext_dark),
    TourPage("💬", "Chat",
        "Messages, pictures and GIFs alongside the video. Hold a message to react or reply, double-tap for ❤️. Type @1:23 " +
            "and everyone can jump to that moment. Tap the faces at the top to see who's here and message someone privately.",
        image = R.drawable.tour_chat, imageDark = R.drawable.tour_chat_dark),
    TourPage("📺", "Watching",
        "Tap the video for the controls. Turn the phone sideways for full screen: the chat becomes a bubble (swipe its window " +
            "right or drag the bubble onto the ✕ to put it away). After a big jump, the ↶ marker takes everyone back.",
        image = R.drawable.tour_watching, imageDark = R.drawable.tour_watching_dark),
    TourPage("🎮", "Games",
        "Play together between videos, or during one. Trivial Dispute is a quiz for the whole room, with a host who " +
            "has opinions. Everyone plays on their own phone or browser.",
        image = R.drawable.tour_games, imageDark = R.drawable.tour_games_dark),
    TourPage("🏠", "Your rooms",
        "When a party ends it's saved, with its playlist, bookmarks and chat. Reopen it from Home and everyone's phone " +
            "reconnects by itself, no scanning. The host can bookmark moments to come back to after a break."),
    TourPage("🔋", "Keep it running",
        "Android may put apps to sleep to save battery, which would stop the party. Let $app run in the background.",
        battery = true),
)

/** A swipe-through tour, full screen. [onDone] runs on Skip or at the end. */
@Composable
fun Tour(pages: List<TourPage>, onDone: () -> Unit) {
    val context = LocalContext.current
    val pager = rememberPagerState { pages.size }
    val scope = rememberCoroutineScope()
    val batteryOff = batteryOptimizationOff()
    val last = pager.currentPage == pages.lastIndex
    BackHandler { if (pager.currentPage > 0) scope.launch { pager.animateScrollToPage(pager.currentPage - 1) } else onDone() }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp)) {
            HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth()) { i ->
                val p = pages[i]
                // The pictures come in a light and a dark set, chosen by the app's theme (which can differ from the system's).
                val pic = if (MaterialTheme.colorScheme.surface.luminance() < 0.5f) p.imageDark ?: p.image else p.image
                val words: @Composable (Alignment.Horizontal, TextAlign) -> Unit = { align, textAlign ->
                    Column(horizontalAlignment = align, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (pic == null) Text(p.emoji, fontSize = 72.sp)
                        Text(p.title,
                            style = MaterialTheme.typography.headlineSmall, textAlign = textAlign)
                        Text(p.text, style = MaterialTheme.typography.bodyLarge, textAlign = textAlign)
                        if (p.battery) {
                            if (batteryOff) Text("✓ All set: it won't be put to sleep.", style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.primary)
                            else FilledTonalButton({ BatteryOptimization.ask(context) }) { Text("Allow running in the background") }
                        }
                    }
                }
                BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
                    val wide = maxWidth > maxHeight && maxWidth >= 600.dp
                    val imageMax = maxHeight * 0.55f
                    when {
                        // Landscape tablets: picture on the left, words on the right.
                        pic != null && wide -> Row(
                            Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(32.dp),
                        ) {
                            Image(painterResource(pic!!), null, Modifier.weight(1.3f).aspectRatio(4f / 3f).clip(RoundedCornerShape(28.dp)), contentScale = ContentScale.Crop)
                            Box(Modifier.weight(1f).verticalScroll(rememberScrollState())) { words(Alignment.Start, TextAlign.Start) }
                        }
                        pic != null -> Column(
                            Modifier.fillMaxSize().widthIn(max = 560.dp), horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
                        ) {
                            Image(painterResource(pic!!), null, Modifier.heightIn(max = imageMax).aspectRatio(4f / 3f)
                                .clip(RoundedCornerShape(28.dp)), contentScale = ContentScale.Crop)
                            Box(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                                words(Alignment.CenterHorizontally, TextAlign.Center)
                            }
                        }
                        else -> Box(Modifier.widthIn(max = 560.dp).verticalScroll(rememberScrollState())) {
                            words(Alignment.CenterHorizontally, TextAlign.Center)
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { if (!last) TextButton(onDone) { Text("Skip") } }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val dotColors = listOf(BrandColors.Blue, BrandColors.Green, BrandColors.Red, BrandColors.Yellow)
                    pages.indices.forEach { i ->
                        val on = i == pager.currentPage
                        val w by androidx.compose.animation.core.animateDpAsState(if (on) 24.dp else 8.dp,
                            androidx.compose.animation.core.spring(dampingRatio = 0.5f, stiffness = 400f), label = "dot")
                        Box(Modifier.size(width = w, height = 8.dp).clip(CircleShape).background(
                            if (on) dotColors[i % dotColors.size] else MaterialTheme.colorScheme.outlineVariant))
                    }
                }
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                    Button({ if (last) onDone() else scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } }, shapes = ButtonDefaults.shapes()) {
                        Text(if (last) "Done" else "Next")
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}

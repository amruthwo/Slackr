// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.amruthwo.slackr.core.FeedLine
import io.github.amruthwo.slackr.core.Ink
import io.github.amruthwo.slackr.core.InkBoard
import io.github.amruthwo.slackr.core.PlayAction
import io.github.amruthwo.slackr.core.PlayCmd
import io.github.amruthwo.slackr.core.PlayKind
import io.github.amruthwo.slackr.core.PlayPhase
import io.github.amruthwo.slackr.core.PlaySecret
import io.github.amruthwo.slackr.core.PlayState
import io.github.amruthwo.slackr.core.ProfileColor
import io.github.amruthwo.slackr.core.party.Party
import kotlinx.coroutines.delay

// ------------------------------------------------------------------ the other party games (core Play.kt)
//
// Blamr, Wouldja Rathr, Fibberish, Sketchy, Spyfail, Crimes Against Productivity and Bingeo, with the same pieces as
// Trivial Dispute (Games.kt) and the same look as play.js in the browser. Pinpointless and Red Flags are in GeoGames.kt.

private const val TRIVIA = "trivia"

/** How each game looks on the list and its start screen. [lengths]: label, rounds, seconds (Sketchy, Spyfail). */
private class GameInfo(
    val a: String, val b: String, val ca: Color, val cb: Color, val cast: Color, val pose: Pose, val min: Int, val about: String,
    val lengths: List<Triple<String, Int, Int?>> = emptyList(), val decks: List<String> = emptyList(),
    val lengthLabel: (Triple<String, Int, Int?>) -> String = { "${it.first} · ${it.second}" },
)

private val INFO: Map<String, GameInfo> = linkedMapOf(
    TRIVIA to GameInfo("Trivial ", "Dispute", BrandColors.Blue, BrandColors.Red, BrandColors.Blue, Pose.THINK, 1,
        "Trivia night. Quick right answers score more, and the last round counts double."),
    PlayKind.BLAMR to GameInfo("Blam", "r", BrandColors.Red, BrandColors.Yellow, BrandColors.Red, Pose.POINT, 2,
        "Who's most likely to…? Everyone votes for someone in the room. Side with the room to score.",
        listOf(Triple("Quick", 6, null), Triple("Standard", 10, null), Triple("Long", 15, null)), listOf("Clean", "Spicy (18+)")),
    PlayKind.RATHR to GameInfo("Wouldja ", "Rathr", BrandColors.Green, BrandColors.Blue, BrandColors.Green, Pose.THINK, 2,
        "Two choices, no fence-sitting. Pick the side the room picks to score.",
        listOf(Triple("Quick", 6, null), Triple("Standard", 10, null), Triple("Long", 15, null)), listOf("Clean", "Spicy (18+)")),
    PlayKind.FIB to GameInfo("Fibber", "ish", BrandColors.Yellow, BrandColors.Red, BrandColors.Yellow, Pose.SMUG, 2,
        "Write fake answers to three real questions, then find the truth among everyone's lies. Points for the truth, and for everyone you fool.",
        listOf(Triple("1 round", 1, null), Triple("2 rounds", 2, null), Triple("3 rounds", 3, null))),
    PlayKind.SKETCHY to GameInfo("Sketch", "y", BrandColors.Blue, BrandColors.Green, BrandColors.Blue, Pose.WAVE, 2,
        "Take turns drawing a word while everyone else guesses. Quicker guesses score more.",
        listOf(Triple("Quick", 1, 60), Triple("Standard", 1, 80), Triple("Long", 2, 80)), listOf("Easy", "Hard")) { "${it.first} · ${it.second}× each" },
    PlayKind.SPYFAIL to GameInfo("Spy", "fail", BrandColors.Red, BrandColors.Blue, BrandColors.Red, Pose.SMUG, 3,
        "Everyone knows the place except the spy. Ask each other questions, out loud or in chat, and catch the spy before they work it out.",
        listOf(Triple("Quick", 3, 180), Triple("Standard", 4, 300), Triple("Long", 6, 420))) { "${it.first} · ${it.second}× ${(it.third ?: 0) / 60} min" },
    PlayKind.CARDS to GameInfo("Crimes Against ", "Productivity", Color.Unspecified, BrandColors.Red, BrandColors.Yellow, Pose.CHEER, 3,
        "Fill in the blank with the funniest card in your hand. A judge, a different one each round, picks the best.",
        listOf(Triple("Quick", 6, null), Triple("Standard", 10, null), Triple("Long", 15, null)), listOf("Office-safe", "Unfiltered (18+)")),
    PlayKind.BINGEO to GameInfo("Binge", "o", BrandColors.Yellow, BrandColors.Green, BrandColors.Green, Pose.CHEER, 1,
        "Movie bingo while you watch. Mark a square when it happens on screen (or in the room). Five in a row wins."),
    PlayKind.PIN to GameInfo("Pin", "pointless", BrandColors.Green, BrandColors.Blue, BrandColors.Green, Pose.POINT, 1,
        "Find the city on a globe with no borders and no labels. The closer your pin, the more you score. 20 seconds each.",
        listOf(Triple("3 cities", 3, null), Triple("5 cities", 5, null), Triple("9 cities", 9, null))) { it.first },
    PlayKind.FLAGS to GameInfo("Red ", "Flags", BrandColors.Red, Color.Unspecified, BrandColors.Red, Pose.THINK, 1,
        "Whose flag is it? Four countries to pick from, and the wrong ones look a lot like it. 10 seconds each; quick answers score more.",
        listOf(Triple("5 flags", 5, null), Triple("10 flags", 10, null), Triple("15 flags", 15, null))) { it.first },
)

private val INK = listOf(Color(0xFF1D1C1D), Color(0xFFE01E5A), Color(0xFF36C5F0), Color(0xFF2EB67D), Color(0xFFECB22E), Color(0xFF8E44AD),
    Color(0xFF8B5A2B), Color.White)
private val WIDTHS = listOf(2, 6, 14)
private val CardBlack = Color(0xFF1D1C1D)

/** Something in the game that's on wants this person (the tab shows a dot). */
internal fun playWaitingOn(p: PlayState, s: PlaySecret?, me: String) = p.running && when (p.phase) {
    PlayPhase.PICK, PlayPhase.WRITE -> me !in p.acted
    PlayPhase.PLAY -> p.kind == PlayKind.CARDS && p.lead != me && me !in p.acted
    PlayPhase.JUDGE, PlayPhase.CHOOSE -> p.lead == me
    PlayPhase.LAST -> s?.gameId == p.gameId && s.spy
    else -> false
}

/** What the tab shows when trivia isn't on: the game that's on, or the list, or a game's start screen and results. */
@Composable
internal fun PlayTab(party: Party, view: String, onView: (String) -> Unit, modifier: Modifier = Modifier) {
    val p by party.play.collectAsState()
    val secret by party.secret.collectAsState()
    val me by party.me.collectAsState()
    val roster by party.roster.collectAsState()
    val perms = rememberPerms(party)
    val font = rememberShowFont()
    val still = rememberReducedMotion()
    val buzz = Buzz(LocalView.current, still)
    val confetti = remember { ConfettiState() }
    val mayStart = perms.muted == null && (perms.isMod || perms.mode == io.github.amruthwo.slackr.core.PartyMode.OPEN)
    val profileOf = { id: String -> roster.firstOrNull { it.profile.nodeId == id }?.profile }
    androidx.compose.foundation.layout.BoxWithConstraints(modifier.fillMaxSize()) {
    // A short panel (under the video): the game drops its big logo and its drawing fits what's left, so it needn't scroll.
    val compact = maxHeight < 600.dp
    val roomFor = maxHeight
    val ctx = PlayCtx(party, p, secret?.takeIf { it.gameId == p.gameId }, me.nodeId, font, buzz, confetti, still,
        colorOf = { id -> (profileOf(id)?.color ?: ProfileColor.SLATE).castColor() },
        nameOf = { id -> p.names[id] ?: profileOf(id)?.name ?: "?" },
        avatarOf = { id -> profileOf(id)?.let { it.emoji to it.color } ?: ("🙂" to ProfileColor.SLATE) },
        people = roster.size, compact = compact, height = roomFor)
    androidx.compose.runtime.CompositionLocalProvider(LocalCompactGame provides compact) {
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            when {
                // Joining is optional: asked first, and anyone watching can join part way.
                p.running && (p.phase == PlayPhase.JOIN || me.nodeId !in p.players) -> {
                    PlayHeader(ctx)
                    JoinIn(ctx)
                }
                p.running -> {
                    PlayHeader(ctx)
                    key(p.gameId, p.phase, p.round, p.lead) {
                        when (p.kind) {
                            PlayKind.BLAMR -> Blamr(ctx)
                            PlayKind.RATHR -> Rathr(ctx)
                            PlayKind.FIB -> Fib(ctx)
                            PlayKind.SKETCHY -> Sketchy(ctx)
                            PlayKind.SPYFAIL -> Spyfail(ctx)
                            PlayKind.CARDS -> Cards(ctx)
                            PlayKind.BINGEO -> Bingeo(ctx)
                            PlayKind.PIN -> Pinpointless(ctx)
                            PlayKind.FLAGS -> RedFlags(ctx)
                        }
                    }
                    if (me.nodeId == p.startedBy || perms.isMod) TextButton(onClick = { ctx.cmd(PlayCmd(PlayAction.END)) },
                        modifier = Modifier.align(Alignment.CenterHorizontally)) { Text("End the game", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                view == "list" || view !in INFO -> GameList(font, still) { onView(it) }
                else -> PlayLobby(ctx, view, mayStart, onBack = { onView("list") })
            }
        }
        Confetti(confetti, Modifier.fillMaxSize())
    }
    }
    }
}

/** The game has a short panel (under the video): cards and such come smaller. */
private val LocalCompactGame = androidx.compose.runtime.staticCompositionLocalOf { false }

/** The join window (who's in so far), or watching a game that's on: Join, or No thanks. */
@Composable
private fun JoinIn(c: PlayCtx) {
    val p = c.p
    val inIt = c.me in p.players
    val joining = p.phase == PlayPhase.JOIN
    val names = p.players.map(c.nameOf)
    Text(when {
        joining && inIt -> "You're in. Waiting for the others to say whether they're playing."
        joining -> "${c.nameOf(p.startedBy)} started ${PlayKind.title(p.kind)}. Want to play?"
        else -> "${PlayKind.title(p.kind)} is on. You're watching; join any time."
    }, style = MaterialTheme.typography.bodyLarge)
    Text("Playing: " + names.joinToString(", ").ifEmpty { "nobody yet" }, style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (!inIt) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        Button(onClick = { c.buzz.tap(); c.cmd(PlayCmd(PlayAction.JOIN)) }, shapes = ButtonDefaults.shapes(),
            modifier = Modifier.weight(1f).height(48.dp)) { FitText("Join") }
        if (joining && c.me !in p.passed) OutlinedButton(onClick = { c.cmd(PlayCmd(PlayAction.PASS)) }, shapes = ButtonDefaults.shapes(),
            modifier = Modifier.weight(1f).height(48.dp)) { FitText("No thanks") }
    }
}

/** What every game screen needs. */
internal class PlayCtx(
    val party: Party, val p: PlayState, val secret: PlaySecret?, val me: String, val font: FontFamily, val buzz: Buzz,
    val confetti: ConfettiState, val still: Boolean, val colorOf: (String) -> Color, val nameOf: (String) -> String,
    val avatarOf: (String) -> Pair<String, ProfileColor>, val people: Int,
    /** A short panel: smaller headers and cards. */
    val compact: Boolean = false,
    /** The whole height the game has. */
    val height: androidx.compose.ui.unit.Dp = 800.dp,
) {
    fun cmd(c: PlayCmd) = party.playCmd(c.copy(gameId = c.gameId ?: p.gameId.ifEmpty { null }))
    val reveal get() = p.phase == PlayPhase.REVEAL
    fun acted(id: String = me) = id in p.acted
}

// ------------------------------------------------------------------ the list and the start screens

@Composable
private fun GameList(font: FontFamily, still: Boolean, pick: (String) -> Unit) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        GameLogo("Games", "", BrandColors.Blue, BrandColors.Blue, font, 36.sp)
        Text("Everyone plays on their own screen. The video keeps playing, and nobody has to play.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    }
    INFO.entries.forEachIndexed { i, (kind, g) ->
        Surface(onClick = { pick(kind) }, shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerLowest,
            border = BorderStroke(2.dp, MaterialTheme.colorScheme.outlineVariant), shadowElevation = 1.dp,
            modifier = Modifier.fillMaxWidth().popIn(i, still)) {
            Row(Modifier.padding(start = 6.dp, end = 12.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Slackling(g.cast, g.pose, Modifier.width(52.dp))
                Column(Modifier.weight(1f)) {
                    GameLogo(g.a, g.b, g.ca, g.cb, font, 20.sp)
                    Text(g.about, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (g.min > 2) Text("${g.min}+ people", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp).background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape).padding(horizontal = 8.dp, vertical = 1.dp))
                }
            }
        }
    }
    Text("Trivia questions from the Open Trivia Database (opentdb.com), CC BY-SA 4.0. Crimes Against Productivity cards from " +
        "Cards Against Humanity (cardsagainsthumanity.com), CC BY-NC-SA 4.0. Map from Natural Earth (naturalearthdata.com). " +
        "Flags from flag-icons (github.com/lipis/flag-icons), MIT.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PlayLobby(c: PlayCtx, kind: String, mayStart: Boolean, onBack: () -> Unit) {
    val g = INFO.getValue(kind)
    val p = c.p
    TextButton(onClick = onBack, modifier = Modifier.offset(x = (-8).dp)) { Text("‹ All games") }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        GameLogo(g.a, g.b, g.ca, g.cb, c.font, 34.sp, Modifier.padding(top = 2.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(vertical = 6.dp)) {
            listOf(BrandColors.Blue to Pose.WAVE, BrandColors.Green to g.pose, BrandColors.Red to Pose.CHEER, BrandColors.Yellow to Pose.SMUG)
                .forEach { (col, pose) -> Slackling(col, pose, Modifier.width(58.dp)) }
        }
        Text(g.about, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    }
    // The game that just finished: the last word, the scores and the awards.
    val finished = p.gameId.isNotEmpty() && p.kind == kind && p.phase == PlayPhase.OVER
    if (finished) {
        val winnerColors = p.winners.map(c.colorOf)
        LaunchedEffect(p.gameId) {
            if (p.winners.isNotEmpty() && c.confetti.celebrated != p.gameId) { c.confetti.celebrated = p.gameId; c.confetti.burst(160, winnerColors + Gold + Color.White) }
        }
        Announcer(p.quip, Pose.POINT)
        if (p.scores.isNotEmpty() && kind != PlayKind.BINGEO) {
            Text("Scores", fontFamily = c.font, fontSize = 18.sp)
            Race(p.scores, p.names, c.me, c.font, c.colorOf, big = true)
        }
        if (p.awards.isNotEmpty()) Text("Awards", fontFamily = c.font, fontSize = 18.sp)
        p.awards.forEachIndexed { i, a ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth().popIn(i * 2, c.still)
                    .background(if (a.gold) Gold.copy(alpha = 0.28f) else MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(14.dp))
                    .padding(start = 6.dp, end = 12.dp, top = 6.dp, bottom = 6.dp)) {
                Slackling(c.colorOf(a.nodeId), runCatching { Pose.valueOf(a.pose) }.getOrDefault(Pose.IDLE), Modifier.width(44.dp))
                Column(Modifier.weight(1f)) {
                    Text(a.title, fontFamily = c.font, fontSize = 17.sp)
                    Text(c.nameOf(a.nodeId), style = MaterialTheme.typography.titleSmall, fontWeight = if (a.nodeId == c.me) FontWeight.Bold else FontWeight.SemiBold)
                    Text(a.line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
    when {
        !mayStart -> Text("A moderator can start a game.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        c.people < g.min -> Text("This one needs at least ${g.min} people.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        else -> {
            var length by rememberSaveable(kind) { mutableIntStateOf(1) }
            var deck by rememberSaveable(kind) { mutableIntStateOf(0) }
            @Composable
            fun Choices(labels: List<String>, chosen: Int, onChoose: (Int) -> Unit) = Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                labels.forEachIndexed { i, label ->
                    if (i == chosen) Button(onClick = { onChoose(i) }, shapes = ButtonDefaults.shapes(), modifier = Modifier.weight(1f).height(48.dp),
                        colors = if (i > 0 && labels === g.decks) ButtonDefaults.buttonColors(containerColor = BrandColors.Red) else ButtonDefaults.buttonColors()) { FitText(label) }
                    else OutlinedButton(onClick = { onChoose(i) }, shapes = ButtonDefaults.shapes(), modifier = Modifier.weight(1f).height(48.dp)) { FitText(label) }
                }
            }
            if (g.lengths.isNotEmpty()) Choices(g.lengths.map(g.lengthLabel), length) { length = it }
            if (g.decks.isNotEmpty()) Choices(g.decks, deck) { deck = it }
            Button(onClick = {
                val l = g.lengths.getOrNull(length)
                c.party.playCmd(PlayCmd(PlayAction.START, kind = kind, rounds = l?.second, seconds = l?.third,
                    deck = if (g.decks.isNotEmpty() && deck > 0) "spicy" else "clean"))
            }, shapes = ButtonDefaults.shapes(), modifier = Modifier.fillMaxWidth().height(52.dp)) {
                Text(if (finished) "Play again" else "Start ${g.a}${g.b}", fontFamily = c.font, fontSize = 20.sp, maxLines = 1)
            }
        }
    }
    if (kind == PlayKind.BINGEO && c.party.state.collectAsState().value.idle)
        Text("Nothing's playing yet: Bingeo is for marking what happens while you watch.", style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.fillMaxWidth())
    if (kind == PlayKind.CARDS) Text("Cards from Cards Against Humanity (cardsagainsthumanity.com), CC BY-NC-SA 4.0. Not connected with Cards Against Humanity LLC.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (kind == PlayKind.FIB) Text("Questions from the Open Trivia Database (opentdb.com), CC BY-SA 4.0.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (kind == PlayKind.PIN) Text("Map from Natural Earth (naturalearthdata.com), public domain.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (kind == PlayKind.FLAGS) Text("Flags from flag-icons (github.com/lipis/flag-icons), MIT.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

// ------------------------------------------------------------------ shared pieces

@Composable
private fun PlayHeader(c: PlayCtx) {
    val p = c.p
    val g = INFO[p.kind] ?: return
    var left by remember { mutableLongStateOf(0L) }
    LaunchedEffect(p.version) {
        while (true) {
            left = if (p.deadlineMeshNs == 0L) 0 else ((p.deadlineMeshNs - (c.party.meshNow() ?: 0L)) / 1_000_000).coerceIn(0, p.phaseMs)
            delay(100)
        }
    }
    val phase = if (p.phase == PlayPhase.JOIN) "Who's playing?" else when (p.kind) {
        PlayKind.BLAMR -> if (c.reveal) "The verdict" else "Point a finger"
        PlayKind.RATHR -> if (c.reveal) "The room says" else "Pick a side"
        PlayKind.FIB -> when (p.phase) {
            PlayPhase.WRITE -> "Write fake answers"
            PlayPhase.PICK -> "Question ${p.step + 1} of ${p.prompts.size} · Find the truth"
            else -> "Question ${p.step + 1} of ${p.prompts.size} · The truth"
        }
        PlayKind.SKETCHY -> when (p.phase) { PlayPhase.CHOOSE -> "${c.nameOf(p.lead)} draws next"; PlayPhase.DRAW -> if (p.lead == c.me) "You're drawing" else "Guess the drawing"; else -> "It was…" }
        PlayKind.SPYFAIL -> when (p.phase) { PlayPhase.TALK -> "Find the spy"; PlayPhase.PICK -> "Vote"; PlayPhase.LAST -> "The spy's last chance"; else -> "Unmasked" }
        PlayKind.CARDS -> when (p.phase) { PlayPhase.PLAY -> if (p.lead == c.me) "You're the judge" else "${c.nameOf(p.lead)} judges"; PlayPhase.JUDGE -> "Judging"; else -> "The winner" }
        PlayKind.PIN -> if (c.reveal) "How close?" else "Find the city"
        PlayKind.FLAGS -> if (c.reveal) "It was…" else "Whose flag?"
        else -> "Watch and mark"
    }
    val turn = if (p.phase == PlayPhase.JOIN) "" else when (p.kind) { PlayKind.BINGEO -> ""; PlayKind.SKETCHY -> "Turn ${p.round} of ${p.rounds * p.players.size.coerceAtLeast(1)} · "; else -> "Round ${p.round} of ${p.rounds} · " }
    val secs = (left + 999) / 1000
    Column {
        if (!c.compact) GameLogo(g.a, g.b, g.ca, g.cb, c.font, 22.sp)
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = if (c.compact) 0.dp else 4.dp)) {
            Text((if (c.compact) PlayKind.title(p.kind) + " · " else "") + turn + phase, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (p.phaseMs > 0) Text(if (secs >= 60) "${secs / 60}:${"%02d".format(secs % 60)}" else "$secs", fontFamily = c.font, fontSize = 22.sp,
                color = if (left < 5_000 && !c.reveal) BrandColors.Red else MaterialTheme.colorScheme.onSurface)
        }
        if (p.phaseMs > 0) Squiggle(frac = (left.toFloat() / p.phaseMs).coerceIn(0f, 1f), color = if (c.reveal) BrandColors.Green else BrandColors.Blue)
    }
}

/** The prompt, question or card, dealt in. */
@Composable
private fun PromptCard(label: String, text: String, labelColor: Color, font: FontFamily, still: Boolean, stamp: String? = null) {
    val deal = remember { Animatable(if (still) 1f else 0f) }
    LaunchedEffect(Unit) { deal.animateTo(1f, androidx.compose.animation.core.spring(dampingRatio = 0.6f, stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow)) }
    Box(Modifier.fillMaxWidth().graphicsLayer { alpha = deal.value.coerceIn(0f, 1f); translationY = (1 - deal.value) * -30 * density; rotationZ = (1 - deal.value) * -4 }
        .clip(RoundedCornerShape(16.dp))) {
        Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLowest, RoundedCornerShape(16.dp)).padding(14.dp)) {
            if (label.isNotEmpty()) Text(label, fontFamily = font, fontSize = 13.sp, color = labelColor)
            Text(text, style = MaterialTheme.typography.titleLarge.copy(fontFamily = FontFamily.Default, fontWeight = FontWeight.Bold, letterSpacing = 0.sp))
        }
        if (stamp != null) Stamp(stamp, font, BrandColors.Red, Modifier.align(Alignment.Center), tilt = -10f)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Chips(ids: List<String>, c: PlayCtx, modifier: Modifier = Modifier) {
    if (ids.isEmpty()) return
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        ids.forEach { id ->
            Text(c.nameOf(id), style = MaterialTheme.typography.labelSmall, color = Color.White,
                modifier = Modifier.background(c.colorOf(id), CircleShape).padding(horizontal = 8.dp, vertical = 1.dp))
        }
    }
}

/** A tile for a person (Blamr, Spyfail's vote): their face and name, the votes they got and from whom. */
@Composable
private fun PersonTiles(c: PlayCtx, stampTop: String?, pick: (Int) -> Unit) {
    val p = c.p
    var mine by remember { mutableIntStateOf(-1) }
    val picked = p.picks[c.me] ?: mine.takeIf { it >= 0 }
    val top = p.counts.values.maxOrNull() ?: 0
    p.options.forEachIndexed { i, id ->
        val n = p.counts[id] ?: 0
        val win = c.reveal && n > 0 && n == top
        val accent = when { win -> BrandColors.Green; !c.reveal && i == picked -> BrandColors.Blue; else -> null }
        Box {
            Tile(i, c.still || c.reveal, !c.reveal && picked == null, { mine = i; c.buzz.tap(); pick(i) },
                accent ?: MaterialTheme.colorScheme.outlineVariant, accent?.copy(alpha = 0.15f) ?: MaterialTheme.colorScheme.surfaceContainerLowest,
                Modifier.alpha(if (c.reveal && !win) 0.5f else 1f)) {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val (emoji, color) = c.avatarOf(id)
                        Avatar(emoji, color, null, AvatarSmall)
                        Text(c.nameOf(id) + if (id == c.me) " (you)" else "", style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f).padding(start = 10.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (c.reveal && n > 0) Text("$n", fontFamily = c.font, fontSize = 18.sp, color = Ochre)
                    }
                    if (c.reveal) Chips(p.picks.filterValues { p.options.getOrNull(it) == id }.keys.toList(), c, Modifier.padding(start = 42.dp, top = 4.dp))
                }
            }
            if (win && stampTop != null) Stamp(stampTop, c.font, BrandColors.Red, Modifier.align(Alignment.Center), size = 22.sp, tilt = -8f)
        }
    }
}

/** How it went for me, or how many are in. */
@Composable
internal fun Status(text: String, color: Color = MaterialTheme.colorScheme.onSurface, celebrate: Boolean = false, c: PlayCtx? = null) {
    LaunchedEffect(Unit) { if (celebrate && c != null) { c.confetti.burst(50); c.buzz.yes() } }
    Box(Modifier.fillMaxWidth().heightIn(min = 30.dp), contentAlignment = Alignment.Center) {
        Text(text, fontFamily = rememberShowFont(), fontSize = 19.sp, color = color, textAlign = TextAlign.Center)
    }
}

@Composable
private fun TextEntry(hint: String, button: String, enabled: Boolean, onSend: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    val send = { if (text.isNotBlank()) { onSend(text.trim()); text = "" } }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(text, { text = it.take(60) }, placeholder = { Text(hint) }, singleLine = true, enabled = enabled,
            shape = RoundedCornerShape(24.dp), modifier = Modifier.weight(1f),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { send() }))
        Button(onClick = send, enabled = enabled && text.isNotBlank(), modifier = Modifier.height(52.dp)) { Text(button) }
    }
}

@Composable
private fun Waiting(c: PlayCtx, who: String, text: String) {
    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Slackling(c.colorOf(who), Pose.THINK, Modifier.width(70.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}

/**
 * Fibberish's writing: a fake for each of the round's questions, all on one screen. Edits go to the host as a
 * draft (so they count if time runs out); Done says you're finished, and changing anything after takes it back.
 */
@Composable
private fun FibWrite(c: PlayCtx) {
    val p = c.p
    val drafts = c.secret?.drafts.orEmpty()
    val texts = remember(p.gameId, p.round) { androidx.compose.runtime.mutableStateListOf(*Array(p.prompts.size) { drafts.getOrElse(it) { "" } }) }
    var edits by remember(p.gameId, p.round) { mutableIntStateOf(0) }
    LaunchedEffect(edits) {
        if (edits == 0) return@LaunchedEffect
        delay(700)
        c.cmd(PlayCmd(PlayAction.WRITE, texts = texts.toList()))
    }
    val done = c.acted()
    val bad = c.secret?.bad.orEmpty()
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    if (!c.compact) Announcer(p.quip, Pose.SMUG)
    p.prompts.forEachIndexed { i, q ->
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("${i + 1}. ${p.hints.getOrNull(i).orEmpty().ifEmpty { "Trivia" }}".uppercase(), style = MaterialTheme.typography.labelSmall,
                color = BrandColors.Red, fontWeight = FontWeight.Bold)
            Text(q, style = if (c.compact) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            OutlinedTextField(texts.getOrElse(i) { "" }, { v -> if (i < texts.size) { texts[i] = v.take(60); edits++ } },
                placeholder = { Text("A fake answer that sounds real") }, singleLine = true, isError = i in bad,
                supportingText = if (i in bad) { { Text("That's the real answer! Write a fake one.") } } else null,
                shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(imeAction = if (i < p.prompts.size - 1) ImeAction.Next else ImeAction.Done),
                keyboardActions = KeyboardActions(onNext = { focus.moveFocus(androidx.compose.ui.focus.FocusDirection.Down) }, onDone = { focus.clearFocus() }))
        }
    }
    val ready = texts.all { it.isNotBlank() }
    Button(onClick = {
        c.buzz.yes(); focus.clearFocus(); edits = 0
        c.cmd(PlayCmd(PlayAction.DONE, texts = texts.toList()))
    }, enabled = ready && !done, shapes = ButtonDefaults.shapes(), modifier = Modifier.fillMaxWidth().height(48.dp)) {
        FitText(if (done) "Done. Change an answer to take it back." else "Done")
    }
    c.secret?.note?.takeIf { it.isNotEmpty() && bad.isEmpty() }?.let { Text(it, color = BrandColors.Red, fontWeight = FontWeight.SemiBold, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center) }
    Status("${p.acted.size} of ${p.players.size.coerceAtLeast(1)} done.")
}

// ------------------------------------------------------------------ Blamr

@Composable
private fun Blamr(c: PlayCtx) {
    val p = c.p
    PromptCard("Who's most likely to", "${p.prompt}?", Ochre, c.font, c.still || c.reveal)
    if (c.reveal) Announcer(p.quip, Pose.POINT)
    PersonTiles(c, "Blamed") { c.cmd(PlayCmd(PlayAction.PICK, pick = it)) }
    val gained = p.gained[c.me]
    when {
        c.reveal && gained != null -> Status("You read the room +$gained", BrandColors.Green, celebrate = true, c = c)
        c.reveal && c.me in p.picks -> Status("Nobody agreed with you.", BrandColors.Red)
        c.reveal -> {}
        else -> Status("${p.acted.size} of ${c.people} in.")
    }
    if (!c.reveal) Announcer(p.quip, Pose.WAVE)
}

// ------------------------------------------------------------------ Wouldja Rathr

@Composable
private fun Rathr(c: PlayCtx) {
    val p = c.p
    var mine by remember { mutableIntStateOf(-1) }
    val picked = p.picks[c.me] ?: mine.takeIf { it >= 0 }
    val total = maxOf(1, (p.counts["0"] ?: 0) + (p.counts["1"] ?: 0))
    Text("Would you rather…", fontFamily = c.font, fontSize = 20.sp, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
    p.options.forEachIndexed { i, side ->
        val color = if (i == 0) BrandColors.Blue else BrandColors.Red
        val n = p.counts["$i"] ?: 0
        val fill by animateFloatAsState(if (c.reveal) n.toFloat() / total else 0f, tween(1000, easing = FastOutSlowInEasing), label = "fill")
        if (i == 1) Text("or", fontFamily = c.font, fontSize = 16.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
        Surface(onClick = { mine = i; c.buzz.tap(); c.cmd(PlayCmd(PlayAction.PICK, pick = i)) }, enabled = !c.reveal && picked == null,
            shape = RoundedCornerShape(18.dp), color = color,
            border = if (!c.reveal && picked == i) BorderStroke(4.dp, MaterialTheme.colorScheme.onSurface) else null,
            modifier = Modifier.fillMaxWidth().heightIn(min = 88.dp).popIn(i, c.still || c.reveal)) {
            Box {
                Box(Modifier.matchParentSize()) { Box(Modifier.fillMaxHeight().fillMaxWidth(fill.coerceIn(0f, 1f)).background(Color.White.copy(alpha = 0.28f))) }
                Column(Modifier.fillMaxWidth().padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(side, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp, textAlign = TextAlign.Center)
                    if (c.reveal) {
                        Text("${100 * n / total}%", fontFamily = c.font, fontSize = 26.sp, color = Color.White)
                        Chips(p.picks.filterValues { it == i }.keys.toList(), c)
                    }
                }
            }
        }
    }
    val gained = p.gained[c.me]
    when {
        c.reveal && gained != null -> Status("With the room +$gained", BrandColors.Green, celebrate = true, c = c)
        c.reveal && c.me in p.picks -> Status("Against the room. Bold.", BrandColors.Red)
        c.reveal -> {}
        else -> Status(if (picked != null) "Locked in. ${p.acted.size} of ${c.people} in." else "${p.acted.size} of ${c.people} in.")
    }
    Announcer(p.quip, if (c.reveal) Pose.POINT else Pose.WAVE)
}

// ------------------------------------------------------------------ Fibberish

@Composable
private fun Fib(c: PlayCtx) {
    val p = c.p
    if (p.phase == PlayPhase.WRITE) { FibWrite(c); return }
    PromptCard(p.hint.ifEmpty { "Trivia" }, p.prompt, BrandColors.Red, c.font, c.still || p.phase != PlayPhase.WRITE)
    if (c.reveal) Announcer(p.quip, Pose.SMUG)
    var mine by remember { mutableIntStateOf(-1) }
    val picked = p.picks[c.me] ?: mine.takeIf { it >= 0 }
    val own = c.secret?.own.orEmpty()
    p.options.forEachIndexed { i, o ->
        val truth = c.reveal && i == p.answer
        val wrong = c.reveal && i == picked && i != p.answer
        val accent = when { truth -> BrandColors.Green; wrong -> BrandColors.Red; !c.reveal && i == picked -> BrandColors.Blue; else -> null }
        Box {
            Tile(i, c.still || c.reveal, !c.reveal && picked == null && i !in own, { mine = i; c.buzz.tap(); c.cmd(PlayCmd(PlayAction.PICK, pick = i)) },
                accent ?: MaterialTheme.colorScheme.outlineVariant, accent?.copy(alpha = 0.15f) ?: MaterialTheme.colorScheme.surfaceContainerLowest,
                Modifier.alpha(if ((c.reveal && accent == null) || (!c.reveal && i in own)) 0.5f else 1f)) {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(26.dp).background(accent ?: MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(8.dp)), contentAlignment = Alignment.Center) {
                            Text("ABCDEFGH".getOrElse(i) { ' ' }.toString(), fontFamily = c.font, fontSize = 14.sp,
                                color = if (accent != null) Color.White else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(o, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f).padding(start = 10.dp))
                        if (!c.reveal && i in own) Text("Yours", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (c.reveal) {
                        val by = p.authors.getOrNull(i).orEmpty()
                        val label = when { i == p.answer -> "The truth"; "~house" in by -> "The house's lie"; by.isNotEmpty() -> by.joinToString(" and ") { c.nameOf(it) } + "'s lie"; else -> "" }
                        if (label.isNotEmpty()) Text(label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 36.dp, top = 2.dp))
                        Chips(p.picks.filterValues { it == i }.keys.toList(), c, Modifier.padding(start = 36.dp, top = 4.dp))
                    }
                }
            }
            if (truth) Stamp("Truth", c.font, BrandColors.Green, Modifier.align(Alignment.Center), size = 22.sp, tilt = -8f)
        }
    }
    val gained = p.gained[c.me]
    when {
        c.reveal && picked == p.answer -> Status("Found the truth +${gained ?: 0}", BrandColors.Green, celebrate = true, c = c)
        c.reveal && gained != null -> Status("You fooled people +$gained", BrandColors.Green, celebrate = true, c = c)
        c.reveal && picked != null -> Status("Fooled!", BrandColors.Red)
        c.reveal -> {}
        else -> Status(if (picked != null) "Locked in. ${p.acted.size} of ${c.people} in." else "${p.acted.size} of ${c.people} in.")
    }
}

// ------------------------------------------------------------------ Sketchy

@Composable
private fun Sketchy(c: PlayCtx) {
    val p = c.p
    val artist = p.lead == c.me
    if (p.phase == PlayPhase.CHOOSE) {
        val words = c.secret?.words.orEmpty()
        if (artist && words.isNotEmpty()) {
            PromptCard("Your turn to draw", "Pick a word. Nobody else can see these.", Ochre, c.font, c.still)
            words.forEachIndexed { i, w ->
                Tile(i, c.still, true, { c.buzz.tap(); c.cmd(PlayCmd(PlayAction.PICK, pick = i)) }, MaterialTheme.colorScheme.outlineVariant,
                    MaterialTheme.colorScheme.surfaceContainerLowest) { Text(w, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(14.dp)) }
            }
        } else Waiting(c, p.lead, "${c.nameOf(p.lead)} is picking something to draw…")
        return
    }
    val word = if (c.reveal) p.result else if (artist) c.secret?.word.orEmpty() else ""
    Text(word.ifEmpty { p.hint }, fontFamily = c.font, fontSize = 24.sp, letterSpacing = if (word.isEmpty()) 2.sp else 0.5.sp,
        color = if (word.isNotEmpty()) BrandColors.Green else MaterialTheme.colorScheme.onSurface, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
    val board by c.party.ink.collectAsState()
    var color by rememberSaveable { mutableIntStateOf(0) }
    var width by rememberSaveable { mutableIntStateOf(1) }
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { DrawingCanvas(c, board, drawing = artist && p.phase == PlayPhase.DRAW, color = color, width = WIDTHS[width]) }
    if (artist && p.phase == PlayPhase.DRAW) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
            // The colors; white is the eraser, below.
            INK.dropLast(1).forEachIndexed { i, col ->
                Box(Modifier.size(30.dp).clip(CircleShape).background(col).border(if (i == color) 3.dp else 1.dp,
                    if (i == color) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outlineVariant, CircleShape)
                    .clickable { color = i })
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
            WIDTHS.indices.forEach { i ->
                Box(Modifier.size(36.dp).clip(CircleShape).background(if (i == width) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh)
                    .clickable { width = i }, contentAlignment = Alignment.Center) {
                    Box(Modifier.size((4 + i * 5).dp).background(MaterialTheme.colorScheme.onSurface, CircleShape))
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val eraser = color == INK.lastIndex
            val tool = Modifier.weight(1f).height(44.dp)
            if (eraser) Button(onClick = { color = 0 }, shapes = ButtonDefaults.shapes(), modifier = tool) { FitText("Eraser") }
            else OutlinedButton(onClick = { color = INK.lastIndex }, shapes = ButtonDefaults.shapes(), modifier = tool) { FitText("Eraser") }
            OutlinedButton(onClick = { c.buzz.tap(); c.party.draw(Ink(p.gameId, p.round, undo = true)) }, enabled = board.strokes.isNotEmpty(),
                shapes = ButtonDefaults.shapes(), modifier = tool) { FitText("Undo") }
            OutlinedButton(onClick = { c.party.draw(Ink(p.gameId, p.round, clear = true)) }, shapes = ButtonDefaults.shapes(), modifier = tool) { FitText("Clear") }
        }
    } else if (p.phase == PlayPhase.DRAW) {
        TextEntry(if (c.acted()) "You got it!" else "Your guess", "Guess", !c.acted()) { c.cmd(PlayCmd(PlayAction.GUESS, text = it)) }
    }
    Feed(p.feed.reversed(), c)
    val gained = p.gained[c.me]
    when {
        c.reveal && gained != null -> Status(if (artist) "Your drawing scored +$gained" else "You got it +$gained", BrandColors.Green, celebrate = true, c = c)
        c.reveal -> Announcer(p.quip, Pose.SMUG)
        else -> Status("${p.acted.size} of ${maxOf(0, c.people - 1)} got it.")
    }
    if (c.reveal && gained != null) Announcer(p.quip, Pose.SMUG)
}

@Composable
private fun Feed(lines: List<FeedLine>, c: PlayCtx) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        lines.take(12).forEach { l ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(c.nameOf(l.nodeId), style = MaterialTheme.typography.labelSmall, color = Color.White,
                    modifier = Modifier.background(c.colorOf(l.nodeId), CircleShape).padding(horizontal = 8.dp, vertical = 1.dp))
                Text(l.text, style = MaterialTheme.typography.bodyMedium, fontWeight = if (l.kind == "guess" || l.kind == "mark") FontWeight.Normal else FontWeight.Bold,
                    color = when (l.kind) { "right" -> BrandColors.Green; "close" -> Ochre; else -> MaterialTheme.colorScheme.onSurface })
            }
        }
    }
}

/** The drawing: what's been drawn, and drawing on it if it's my turn (sent in pieces, a few times a second). */
@Composable
private fun DrawingCanvas(c: PlayCtx, board: InkBoard, drawing: Boolean, color: Int, width: Int) {
    val p = c.p
    val pending = remember { mutableStateListOf<Int>() }
    var strokeId by remember { mutableIntStateOf(0) }
    var current by remember { mutableIntStateOf(-1) }
    var size by remember { mutableStateOf(androidx.compose.ui.geometry.Size.Zero) }
    // The gesture below is set up once a turn: it reads the color, width and strokes as they are now, not as they were
    // then (it used to send every stroke in the first color, black, after showing it in the right one).
    val colorNow by androidx.compose.runtime.rememberUpdatedState(color)
    val widthNow by androidx.compose.runtime.rememberUpdatedState(width)
    fun flush() {
        if (current < 0 || pending.isEmpty()) return
        c.party.draw(Ink(p.gameId, p.round, current, colorNow, widthNow, pending.toList()))
        pending.clear()
    }
    LaunchedEffect(drawing) { while (drawing) { delay(60); flush() } }
    val flushNow by androidx.compose.runtime.rememberUpdatedState(::flush)
    fun pt(o: Offset) = listOf((o.x / size.width * 1000).toInt().coerceIn(0, 1000), (o.y / size.height * 1000).toInt().coerceIn(0, 1000))
    val strokes = if (board.gameId == p.gameId && board.round == p.round) board.strokes else emptyList()
    // Square, as big as fits: the width, or the height left under the header, word and guess box.
    Box(Modifier.widthIn(max = minOf(460.dp, (c.height - 230.dp).coerceAtLeast(160.dp))).fillMaxWidth().aspectRatio(1f)
        .clip(RoundedCornerShape(16.dp)).background(Color.White)
        .border(2.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))
        .then(if (!drawing) Modifier else Modifier.pointerInput(p.round) {
            // Every touch on the canvas is drawing, from the first moment: claimed at once, so the page under it
            // doesn't scroll (and move the canvas) while you draw. A touch that doesn't move is a dot.
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                down.consume()
                strokeId = maxOf(strokeId, c.party.ink.value.strokes.maxOfOrNull { it.id } ?: 0) + 1
                current = strokeId; pending.clear(); pending += pt(down.position)
                var moved = false
                while (true) {
                    val ev = awaitPointerEvent()
                    val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                    if (!ch.pressed) { ch.consume(); break }
                    if (ch.position != ch.previousPosition) { pending += pt(ch.position); moved = true }
                    ch.consume()
                }
                if (!moved) {
                    c.party.draw(Ink(p.gameId, p.round, strokeId, colorNow, widthNow, pending.take(2)))
                    pending.clear()
                } else flushNow()
                current = -1
            }
        })) {
        Canvas(Modifier.fillMaxSize()) {
            size = this.size
            val k = this.size.width / 1000f
            fun path(pts: List<Int>, from: List<Int> = emptyList()): Path = Path().apply {
                val all = from + pts
                moveTo(all[0] * k, all[1] * k)
                var i = 2
                while (i + 1 < all.size) { lineTo(all[i] * k, all[i + 1] * k); i += 2 }
            }
            for (s in strokes) {
                if (s.pts.size < 2) continue
                val col = INK.getOrElse(s.color) { INK[0] }
                if (s.pts.size == 2) drawCircle(col, s.width * k * 1.5f, Offset(s.pts[0] * k, s.pts[1] * k))
                else drawPath(path(s.pts), col, style = Stroke(s.width * k * 3, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            // The bit of my stroke not sent yet, joined on to what's been sent.
            if (current >= 0 && pending.size >= 2) {
                val sent = strokes.firstOrNull { it.id == current }?.pts?.takeLast(2).orEmpty()
                val col = INK.getOrElse(color) { INK[0] }
                val all = sent + pending
                if (all.size == 2) drawCircle(col, width * k * 1.5f, Offset(all[0] * k, all[1] * k))
                else drawPath(path(pending.toList(), sent), col, style = Stroke(width * k * 3, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
    }
}

// ------------------------------------------------------------------ Spyfail

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Spyfail(c: PlayCtx) {
    val p = c.p
    val s = c.secret
    if (c.reveal) {
        PromptCard("The place was", p.hint, BrandColors.Red, c.font, c.still)
        Text(p.result, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Slackling(c.colorOf(p.lead), if (p.gained[p.lead] != null) Pose.SMUG else Pose.FACEPALM, Modifier.width(60.dp))
            Text(buildAnnotatedString { withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(c.nameOf(p.lead)) }; append(" was the spy") },
                style = MaterialTheme.typography.titleMedium)
        }
        Announcer(p.quip, Pose.POINT)
        val gained = p.gained[c.me]
        if (gained != null) Status("+$gained", BrandColors.Green, celebrate = true, c = c)
        else Status(if (s?.spy == true) "Caught." else "The spy got away.", BrandColors.Red)
        return
    }
    // The role card: tap to peek, so nobody reads it over your shoulder.
    var peek by rememberSaveable(p.gameId, p.round) { mutableStateOf(false) }
    Surface(onClick = { peek = !peek }, shape = RoundedCornerShape(18.dp),
        color = if (peek) MaterialTheme.colorScheme.surfaceContainerLowest else CardBlack,
        border = if (peek) BorderStroke(2.dp, MaterialTheme.colorScheme.outlineVariant) else null,
        modifier = Modifier.fillMaxWidth().heightIn(min = 110.dp)) {
        Column(Modifier.padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically)) {
            when {
                s == null -> Text("Dealing…", color = Color.White)
                !peek -> Text("Tap to see your role", color = Color.White, fontWeight = FontWeight.SemiBold)
                s.spy -> {
                    Text("You're the spy", fontFamily = c.font, fontSize = 26.sp, color = BrandColors.Red)
                    Text("Work out where everyone is without giving yourself away.", textAlign = TextAlign.Center)
                }
                else -> {
                    Text("The place", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(s.place, fontFamily = c.font, fontSize = 26.sp)
                    if (s.role.isNotEmpty()) Text("You're the ${s.role.lowercase()}")
                }
            }
        }
    }
    var confirm by remember { mutableStateOf<Int?>(null) }
    @Composable
    fun Places(tap: Boolean) = FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        p.list.forEachIndexed { i, place ->
            Text(place, style = MaterialTheme.typography.labelLarge, modifier = Modifier.clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .then(if (tap) Modifier.clickable { if (p.phase == PlayPhase.TALK) confirm = i else c.cmd(PlayCmd(PlayAction.GUESS, pick = i)) } else Modifier)
                .padding(horizontal = 12.dp, vertical = 6.dp))
        }
    }
    when (p.phase) {
        PlayPhase.TALK -> {
            Announcer(p.quip, Pose.WAVE)
            var called by remember { mutableStateOf(false) }
            Button(onClick = { called = true; c.cmd(PlayCmd(PlayAction.ACCUSE)) }, enabled = !called, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                Text(if (called) "Vote called" else "Call a vote")
            }
            Text(if (s?.spy == true) "Where is everyone? Tap your guess (you get one)." else "Places it could be", fontFamily = c.font, fontSize = 16.sp)
            Places(tap = s?.spy == true)
        }
        PlayPhase.PICK -> {
            PromptCard("", "Who's the spy?", BrandColors.Red, c.font, c.still)
            PersonTiles(c, null) { c.cmd(PlayCmd(PlayAction.PICK, pick = it)) }
            Status("${p.acted.size} of ${c.people} voted.")
            Announcer(p.quip, Pose.THINK)
        }
        PlayPhase.LAST -> {
            Announcer(p.quip, Pose.POINT)
            if (s?.spy == true) { Text("Where is everyone? One guess.", fontFamily = c.font, fontSize = 16.sp); Places(tap = true) }
            else Waiting(c, p.lead, "${c.nameOf(p.lead)} is guessing the place…")
        }
    }
    confirm?.let { i ->
        AlertDialog(onDismissRequest = { confirm = null }, title = { Text("Guess ${p.list.getOrElse(i) { "" }}?") },
            text = { Text("If you're wrong, the spy loses.") },
            confirmButton = { TextButton(onClick = { confirm = null; c.cmd(PlayCmd(PlayAction.GUESS, pick = i)) }) { Text("Guess") } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Not yet") } })
    }
}

// ------------------------------------------------------------------ Crimes Against Productivity

/** The black card with [answer]'s cards in its blanks (or after it, for a question). */
@Composable
private fun BlackCard(prompt: String, answer: List<String>, need: Int, font: FontFamily) {
    val cards = answer.map { it.removeSuffix(".") }
    val text = buildAnnotatedString {
        val parts = prompt.split("_")
        parts.forEachIndexed { i, part ->
            append(part)
            if (i < parts.size - 1) {
                val card = cards.getOrNull(i)
                if (card != null) withStyle(SpanStyle(color = BrandColors.Yellow)) { append(card) } else append("______")
            }
        }
        if (parts.size == 1 && cards.isNotEmpty()) withStyle(SpanStyle(color = BrandColors.Yellow)) { append(" " + cards.joinToString(" / ")) }
    }
    Box(Modifier.fillMaxWidth().background(CardBlack, RoundedCornerShape(16.dp)).padding(16.dp)) {
        Text(text, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 19.sp, lineHeight = 26.sp, modifier = Modifier.padding(bottom = if (need > 1) 14.dp else 0.dp))
        if (need > 1) Text("Pick $need", fontFamily = font, fontSize = 13.sp, color = BrandColors.Yellow, modifier = Modifier.align(Alignment.BottomEnd))
    }
}

@Composable
private fun WhiteCard(lines: List<String>, selected: Boolean, enabled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, order: String = "",
                      by: String = "", win: Boolean = false, dim: Boolean = false, short: Boolean = LocalCompactGame.current) {
    Surface(onClick = onClick, enabled = enabled, shape = RoundedCornerShape(12.dp), color = Color.White,
        border = BorderStroke(if (selected || win) 3.dp else 2.dp, when { win -> BrandColors.Green; selected -> BrandColors.Blue; else -> MaterialTheme.colorScheme.outlineVariant }),
        shadowElevation = 2.dp, modifier = modifier.heightIn(min = if (short) 60.dp else 92.dp).alpha(if (dim) 0.55f else 1f)) {
        Box(Modifier.padding(10.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                lines.forEach { Text(it, color = CardBlack, fontWeight = FontWeight.Bold, fontSize = 14.sp, lineHeight = 18.sp) }
                if (by.isNotEmpty()) Text(by, color = Color(0xFF616061), style = MaterialTheme.typography.labelMedium)
            }
            if (order.isNotEmpty()) Text(order, fontFamily = rememberShowFont(), fontSize = 16.sp, color = BrandColors.Blue, modifier = Modifier.align(Alignment.BottomEnd))
        }
    }
}

/** Cards two to a row. */
@Composable
internal fun <T> TwoUp(items: List<T>, content: @Composable (Int, T, Modifier) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items.chunked(2).forEachIndexed { row, pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEachIndexed { j, item -> content(row * 2 + j, item, Modifier.weight(1f)) }
                if (pair.size == 1) Box(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun Cards(c: PlayCtx) {
    val p = c.p
    val judge = p.lead == c.me
    if (p.phase == PlayPhase.PLAY) {
        val chosen = remember { mutableStateListOf<String>() }
        BlackCard(p.prompt, chosen, p.need, c.font)
        if (judge) {
            Waiting(c, c.me, "You're the judge. The cards are coming.")
        } else {
            val hand = c.secret?.hand.orEmpty()
            TwoUp(hand) { i, card, m ->
                val n = chosen.indexOf(card)
                WhiteCard(listOf(card), n >= 0, !c.acted(), {
                    c.buzz.tap()
                    if (n >= 0) chosen.remove(card) else { if (chosen.size >= p.need) chosen.removeAt(0); chosen += card }
                }, m.popIn(i, c.still), order = if (n >= 0 && p.need > 1) "${n + 1}" else "")
            }
            Button(onClick = { c.buzz.yes(); c.cmd(PlayCmd(PlayAction.PLAY, texts = chosen.toList())) }, enabled = !c.acted() && chosen.size == p.need,
                modifier = Modifier.fillMaxWidth().height(52.dp)) {
                Text(if (c.acted()) "Played" else if (p.need > 1) "Play ${chosen.size}/${p.need}" else "Play", fontFamily = c.font, fontSize = 18.sp)
            }
        }
        Status("${p.acted.size} of ${maxOf(0, c.people - 1)} played.")
        Announcer(p.quip, Pose.WAVE)
        return
    }
    BlackCard(p.prompt, if (c.reveal && p.answer >= 0) p.options[p.answer].split("\n") else emptyList(), p.need, c.font)
    if (c.reveal) Announcer(p.quip, Pose.CHEER)
    TwoUp(p.options) { i, option, m ->
        val win = c.reveal && i == p.answer
        Box(m) {
            WhiteCard(option.split("\n"), false, judge && !c.reveal, { c.buzz.yes(); c.cmd(PlayCmd(PlayAction.PICK, pick = i)) }, Modifier.fillMaxWidth().popIn(i, c.still || c.reveal),
                by = if (c.reveal) p.authors.getOrNull(i)?.firstOrNull()?.let(c.nameOf).orEmpty() else "", win = win, dim = c.reveal && !win)
            if (win) Stamp("Winner", c.font, BrandColors.Green, Modifier.align(Alignment.Center), size = 20.sp, tilt = -10f)
        }
    }
    when {
        c.reveal && p.gained[c.me] != null -> Status("You win the round!", BrandColors.Green, celebrate = true, c = c)
        c.reveal -> {}
        judge -> Status("Tap the one you like best.")
        else -> { Status("${c.nameOf(p.lead)} is choosing…"); Announcer(p.quip, Pose.THINK) }
    }
}

// ------------------------------------------------------------------ Bingeo

@Composable
private fun Bingeo(c: PlayCtx) {
    val p = c.p
    Announcer(p.quip, Pose.CHEER)
    val card = c.secret?.card.orEmpty()
    val serverMarks = c.secret?.marked.orEmpty().toSet()
    // Shown at once when tapped; the host's copy takes over when it comes.
    var local by remember(c.secret?.version) { mutableStateOf(serverMarks) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        card.chunked(5).forEachIndexed { row, squares ->
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                squares.forEachIndexed { col, text ->
                    val i = row * 5 + col
                    val free = i == 12
                    val on = i in local
                    val bg = when { free -> BrandColors.Green; on -> BrandColors.Yellow; else -> MaterialTheme.colorScheme.surfaceContainerLowest }
                    Box(Modifier.weight(1f).aspectRatio(1f).clip(RoundedCornerShape(10.dp)).background(bg)
                        .border(2.dp, if (on || free) bg.copy(alpha = 0.6f) else MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp))
                        .clickable(enabled = !free) {
                            c.buzz.tap()
                            local = if (on) local - i else local + i
                            c.cmd(PlayCmd(PlayAction.MARK, pick = i))
                        }.padding(3.dp), contentAlignment = Alignment.Center) {
                        Text(text, fontSize = if (free) 15.sp else 10.sp, lineHeight = 12.sp, textAlign = TextAlign.Center, maxLines = 5, overflow = TextOverflow.Ellipsis,
                            fontFamily = if (free) c.font else FontFamily.Default, fontWeight = FontWeight.SemiBold,
                            color = when { free -> Color.White; on -> CardBlack; else -> MaterialTheme.colorScheme.onSurface })
                    }
                }
            }
        }
    }
    val near = p.best.filterValues { it >= 4 }.keys.map { c.nameOf(it) + if (it == c.me) " (you)" else "" }
    if (near.isNotEmpty()) Text("One away: ${near.joinToString(", ")}", color = BrandColors.Red, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
    Feed(p.feed.reversed(), c)
}

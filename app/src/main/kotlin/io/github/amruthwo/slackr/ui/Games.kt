// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.ui

import android.os.Build
import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.key
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.amruthwo.slackr.core.AwardKind
import io.github.amruthwo.slackr.core.Daily
import io.github.amruthwo.slackr.core.GameAction
import io.github.amruthwo.slackr.core.GameCmd
import io.github.amruthwo.slackr.core.GamePhase
import io.github.amruthwo.slackr.core.GameState
import io.github.amruthwo.slackr.core.TriviaGame
import io.github.amruthwo.slackr.core.party.Party
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.sin
import kotlin.random.Random

// ------------------------------------------------------------------ Trivial Dispute (the Games tab) and the effects kit
//
// The same look as games.js in the browser: the cast, the game-show font, a squiggly countdown, springy tiles, rubber
// stamps, confetti, scores that count up, a race track, the announcer and the awards. The host runs the game.

private val DIFFICULTY = listOf("Easy", "Medium", "Hard")
internal val Gold = Color(0xFFF5B82E)
internal val Ochre = Color(0xFFB58300)

/** The game-show face (Lilita One, OFL), from the web client's assets so there's one copy. */
@Composable
internal fun rememberShowFont(): FontFamily {
    return ShowFont
}

/** A game wants something from this person (a vote or an answer they haven't given yet): the tab shows a dot. */
internal fun gameWaitingOn(g: GameState, me: String) = g.running && when (g.phase) {
    GamePhase.VOTING -> me !in g.votes
    GamePhase.QUESTION -> me !in g.answered
    else -> false
}

private val AWARD_POSE = mapOf(
    AwardKind.CHAMPION to Pose.TROPHY, AwardKind.SHARPSHOOTER to Pose.POINT, AwardKind.ON_FIRE to Pose.CHEER,
    AwardKind.QUICK_DRAW to Pose.WAVE, AwardKind.SLOW_AND_STEADY to Pose.THINK, AwardKind.CONFIDENTLY_WRONG to Pose.SHRUG,
    AwardKind.LITIGATOR to Pose.SMUG, AwardKind.SHOWED_UP to Pose.IDLE,
)

/** Small haptic moments (Android only: browsers on iPhones can't). */
internal class Buzz(private val view: android.view.View, private val off: Boolean) {
    fun tick() { if (!off) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }
    fun tap() { if (!off) view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY) }
    fun yes() { if (!off) view.performHapticFeedback(if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.LONG_PRESS) }
    fun no() { if (!off) view.performHapticFeedback(if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.REJECT else HapticFeedbackConstants.LONG_PRESS) }
    fun thud() { if (!off) view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS) }
}

/** The Games tab: the list of games, Trivial Dispute, or one of the others (PlayGames.kt). */
@Composable
internal fun GamesTab(party: Party, modifier: Modifier = Modifier) {
    val g by party.game.collectAsState()
    val play by party.play.collectAsState()
    // Opened after a game ended: its results; otherwise the list.
    var view by rememberSaveable { mutableStateOf(when {
        play.gameId.isNotEmpty() && play.phase == io.github.amruthwo.slackr.core.PlayPhase.OVER -> play.kind
        g.gameId.isNotEmpty() && !g.running -> "trivia"
        else -> "list"
    }) }
    // A game that just finished: its results (and awards) stay up.
    var lastTrivia by remember { mutableStateOf(g.phase to g.gameId) }
    var lastPlay by remember { mutableStateOf(play.phase to play.gameId) }
    LaunchedEffect(g.phase, g.gameId) {
        if (g.phase == GamePhase.OVER && lastTrivia.first != GamePhase.OVER && lastTrivia.second == g.gameId && g.gameId.isNotEmpty()) view = "trivia"
        lastTrivia = g.phase to g.gameId
    }
    LaunchedEffect(play.phase, play.gameId) {
        if (play.phase == io.github.amruthwo.slackr.core.PlayPhase.OVER && lastPlay.first != io.github.amruthwo.slackr.core.PlayPhase.OVER &&
            lastPlay.second == play.gameId && play.gameId.isNotEmpty()) view = play.kind
        lastPlay = play.phase to play.gameId
    }
    // Back from a game's start screen or results: the list of games.
    androidx.activity.compose.BackHandler(enabled = view != "list" && !g.running && !play.running) { view = "list" }
    when {
        g.running || (view == "trivia" && !play.running) -> TriviaTab(party, modifier) { view = "list" }
        else -> PlayTab(party, view, { view = it }, modifier)
    }
}

@Composable
private fun TriviaTab(party: Party, modifier: Modifier, onBack: () -> Unit) {
    val g by party.game.collectAsState()
    val me by party.me.collectAsState()
    val roster by party.roster.collectAsState()
    val perms = rememberPerms(party)
    val font = rememberShowFont()
    val still = rememberReducedMotion()
    val buzz = Buzz(LocalView.current, still)
    val mayStart = perms.muted == null && (perms.isMod || perms.mode == io.github.amruthwo.slackr.core.PartyMode.OPEN)
    val colorOf = { id: String -> (roster.firstOrNull { it.profile.nodeId == id }?.profile?.color ?: io.github.amruthwo.slackr.core.ProfileColor.SLATE).castColor() }
    val confetti = remember { ConfettiState() }
    var jolt by remember { mutableIntStateOf(0) }
    val joltX = remember { Animatable(0f) }
    LaunchedEffect(jolt) { if (jolt > 0 && !still) { joltX.animateTo(0f, keyframes { durationMillis = 300; 5f at 60; -5f at 130; 3f at 200; 0f at 300 }) } }

    Box(modifier.fillMaxSize().clip(RoundedCornerShape(0.dp))) {
        Column(
            Modifier.fillMaxSize().graphicsLayer { translationX = joltX.value * density }.verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (!g.running) {
                TextButton(onClick = onBack, modifier = Modifier.offset(x = (-8).dp)) { Text("‹ All games") }
                Lobby(g, me.nodeId, mayStart, font, colorOf, confetti, still) { rounds, per -> party.gameCmd(GameCmd(GameAction.START, rounds = rounds, perRound = per)) }
                return@Column
            }
            Header(party, g, font, buzz, me.nodeId)
            // Everything below restarts its entrance when the moment changes (a new phase or question).
            key(g.gameId, g.phase, g.round, g.number) {
                when (g.phase) {
                    GamePhase.VOTING -> {
                        Announcer(g.quip, Pose.WAVE)
                        Voting(g, me.nodeId, font, buzz) { party.gameCmd(GameCmd(GameAction.VOTE, category = it)) }
                    }
                    GamePhase.QUESTION, GamePhase.REVEAL -> {
                        QuestionAndReveal(g, me.nodeId, font, colorOf(me.nodeId), colorOf, buzz, confetti, still, onJolt = { jolt++ },
                            answer = { pick -> party.gameCmd(GameCmd(GameAction.ANSWER, questionId = g.question!!.id, pick = pick)) },
                            dispute = { party.gameCmd(GameCmd(GameAction.DISPUTE, questionId = g.question!!.id)) })
                    }
                    GamePhase.SCORES -> {
                        Announcer(g.quip, Pose.POINT)
                        Race(g, me.nodeId, font, colorOf, big = true)
                    }
                    GamePhase.OVER -> {}
                }
            }
            if (me.nodeId == g.startedBy || perms.isMod) TextButton(onClick = { party.gameCmd(GameCmd(GameAction.END)) }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                Text("End the game", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Confetti(confetti, Modifier.fillMaxSize())
    }
}

// ------------------------------------------------------------------ pieces

@Composable
private fun Logo(font: FontFamily, size: TextUnit, modifier: Modifier = Modifier) = GameLogo("Trivial ", "Dispute", BrandColors.Blue, BrandColors.Red, font, size, modifier)

/** A game's name in the game-show face, in two colors, tilted a little. [a] in Unspecified: the text color. */
@Composable
internal fun GameLogo(a: String, b: String, ca: Color, cb: Color, font: FontFamily, size: TextUnit, modifier: Modifier = Modifier) {
    val ink = if (ca == Color.Unspecified) MaterialTheme.colorScheme.onSurface else ca
    Text(
        buildAnnotatedString {
            withStyle(SpanStyle(color = ink)) { append(a) }
            withStyle(SpanStyle(color = cb)) { append(b) }
        },
        style = TextStyle(fontFamily = font, fontSize = size, letterSpacing = 0.5.sp,
            shadow = androidx.compose.ui.graphics.Shadow(Color.Black.copy(alpha = 0.12f), Offset(3f, 3f), 0f)),
        modifier = modifier.rotate(-2f),
    )
}

@Composable
private fun Header(party: Party, g: GameState, font: FontFamily, buzz: Buzz, me: String) {
    var left by remember { mutableLongStateOf(0L) }
    LaunchedEffect(g.version) {
        var lastSec = -1L
        while (true) {
            // About 30 times a second: the time left (the wave itself moves every frame, in Squiggle).
            delay(33)
            val now = party.meshNow() ?: 0L
            left = ((g.deadlineMeshNs - now) / 1_000_000).coerceIn(0, g.phaseMs)
            val s = (left + 999) / 1000
            if (s != lastSec) {
                if (g.phase == GamePhase.QUESTION && s in 1..5 && me !in g.answered) buzz.tick()
                lastSec = s
            }
        }
    }
    val secs = (left + 999) / 1000
    val urgent = g.phase == GamePhase.QUESTION && left < 5_000
    val beat = remember { Animatable(1f) }
    LaunchedEffect(secs) { if (urgent) { beat.snapTo(1.5f); beat.animateTo(1f, tween(400, easing = FastOutSlowInEasing)) } }
    Column {
        Logo(font, 22.sp)
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
            val cat = if (g.category == TriviaGame.ANYTHING) "A bit of everything" else g.category
            Text(
                when (g.phase) {
                    GamePhase.VOTING -> "Round ${g.round} of ${g.rounds}"
                    GamePhase.SCORES -> "After round ${g.round} of ${g.rounds}"
                    else -> "Round ${g.round} of ${g.rounds} · $cat · ${g.number}/${g.perRound}"
                },
                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text("$secs", fontFamily = font, fontSize = 22.sp, color = if (urgent) BrandColors.Red else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.scale(beat.value))
        }
        Squiggle(
            frac = if (g.phaseMs > 0) (left.toFloat() / g.phaseMs).coerceIn(0f, 1f) else 0f,
            color = when (g.phase) { GamePhase.QUESTION -> BrandColors.Blue; GamePhase.VOTING -> BrandColors.Yellow; else -> BrandColors.Green },
        )
        if (g.final && g.phase != GamePhase.SCORES) Stamp("Final round · double points", font, BrandColors.Red, Modifier.padding(top = 6.dp), size = 15.sp, tilt = -3f)
    }
}

/**
 * The countdown: a wavy line that gets shorter as time runs out, and livelier near the end (taller waves that roll
 * faster). The wave's position builds up frame by frame, so speeding up stays smooth; the wavelength stays put.
 */
@Composable
internal fun Squiggle(frac: Float, color: Color) {
    val still = rememberReducedMotion()
    val urgency by androidx.compose.runtime.rememberUpdatedState(1f - frac)
    val phase = remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    LaunchedEffect(still) {
        if (still) return@LaunchedEffect
        var last = 0L
        while (true) withFrameNanos { n ->
            if (last != 0L) phase.floatValue = (phase.floatValue + (n - last) / 1e9f * (3f + urgency * 9f)) % (2f * PI.toFloat() * 1000f)
            last = n
        }
    }
    Canvas(Modifier.fillMaxWidth().height(16.dp).padding(top = 4.dp)) {
        val amp = (1.5f + urgency * 3.5f) * density / 2f
        val wavelength = size.width / 12f
        val len = size.width * frac
        if (len < 2f) return@Canvas
        val p = Path()
        var x = 0f
        p.moveTo(0f, size.height / 2 + sin(-phase.floatValue) * amp)
        while (x <= len) {
            p.lineTo(x, size.height / 2 + sin(x / wavelength * 2f * PI.toFloat() - phase.floatValue) * amp)
            x += 2f
        }
        drawPath(p, color, style = Stroke(3.5f * density / 1.5f, cap = StrokeCap.Round))
    }
}

/** A rubber stamp that thumps in. */
@Composable
internal fun Stamp(text: String, font: FontFamily, ink: Color, modifier: Modifier = Modifier, size: TextUnit = 28.sp, tilt: Float = -12f) {
    val still = rememberReducedMotion()
    val s = remember { Animatable(if (still) 1f else 2.6f) }
    val a = remember { Animatable(if (still) 1f else 0f) }
    LaunchedEffect(Unit) {
        launch { a.animateTo(1f, tween(120)) }
        s.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessMediumLow))
    }
    Text(text.uppercase(), fontFamily = font, fontSize = size, letterSpacing = 1.5.sp, color = ink,
        modifier = modifier.graphicsLayer { scaleX = s.value; scaleY = s.value; rotationZ = tilt; alpha = a.value }
            .border(3.dp, ink, RoundedCornerShape(8.dp)).background(Color.White.copy(alpha = 0.3f), RoundedCornerShape(8.dp))
            .padding(horizontal = 12.dp, vertical = 2.dp))
}

/** The announcer: the host character with a speech bubble that pops up. */
@Composable
internal fun Announcer(quip: String, pose: Pose) {
    if (quip.isBlank()) return
    val still = rememberReducedMotion()
    val s = remember { Animatable(if (still) 1f else 0.3f) }
    LaunchedEffect(quip) { s.snapTo(if (still) 1f else 0.3f); s.animateTo(1f, spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessMedium)) }
    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Slackling(BrandColors.Yellow, pose, Modifier.width(44.dp))
        Text(quip, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f)
                .graphicsLayer { scaleX = s.value; scaleY = s.value; alpha = s.value.coerceIn(0f, 1f); transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 1f) }
                .background(MaterialTheme.colorScheme.surfaceContainerLowest, RoundedCornerShape(16.dp, 16.dp, 16.dp, 4.dp))
                .border(2.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp, 16.dp, 16.dp, 4.dp))
                .padding(horizontal = 12.dp, vertical = 8.dp))
    }
}

/** Springs in, one after another. */
@Composable
internal fun Modifier.popIn(i: Int, still: Boolean): Modifier {
    val p = remember { Animatable(if (still) 1f else 0f) }
    LaunchedEffect(Unit) { delay(i * 70L); p.animateTo(1f, spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessMediumLow)) }
    return this.graphicsLayer { val v = p.value; alpha = v.coerceIn(0f, 1f); scaleX = 0.85f + 0.15f * v; scaleY = scaleX; translationY = (1 - v) * 16 * density }
}

@Composable
internal fun Tile(
    i: Int, still: Boolean, enabled: Boolean, onClick: () -> Unit, border: Color, bg: Color, modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Surface(
        onClick = onClick, enabled = enabled, shape = RoundedCornerShape(14.dp), color = bg,
        border = BorderStroke(2.dp, border),
        modifier = modifier.fillMaxWidth().heightIn(min = 50.dp).popIn(i, still),
        shadowElevation = 1.dp,
    ) { content() }
}

@Composable
private fun Voting(g: GameState, me: String, font: FontFamily, buzz: Buzz, vote: (String) -> Unit) {
    val still = rememberReducedMotion()
    val counts = g.votes.values.groupingBy { it }.eachCount()
    val mine = g.votes[me]
    g.categories.forEachIndexed { i, c ->
        val chosen = c == mine
        Tile(i, still, true, { buzz.tap(); vote(c) }, if (chosen) BrandColors.Blue else MaterialTheme.colorScheme.outlineVariant,
            if (chosen) BrandColors.Blue.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceContainerLowest) {
            Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (c == TriviaGame.ANYTHING) "A bit of everything" else c, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                val n = counts[c] ?: 0
                if (n > 0) {
                    val bump = remember { Animatable(1f) }
                    LaunchedEffect(n) { if (!still) { bump.snapTo(1.6f); bump.animateTo(1f, tween(350)) } }
                    Text("$n", fontFamily = font, fontSize = 18.sp, color = Ochre, modifier = Modifier.scale(bump.value))
                }
            }
        }
    }
    Text(if (mine == null) "Most votes wins. A tie is settled at random." else "Voted. You can change it until time's up.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuestionAndReveal(
    g: GameState, me: String, font: FontFamily, myColor: Color, colorOf: (String) -> Color, buzz: Buzz, confetti: ConfettiState,
    still: Boolean, onJolt: () -> Unit, answer: (Int) -> Unit, dispute: () -> Unit,
) {
    val q = g.question ?: return
    val reveal = g.phase == GamePhase.REVEAL
    var mine by remember(q.id) { mutableIntStateOf(-1) }
    val picked = g.picks[me] ?: mine.takeIf { it >= 0 }
    val gained = g.gained[me]
    var hop by remember { mutableIntStateOf(0) }
    var wobble by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        if (!reveal) return@LaunchedEffect
        when {
            gained != null -> { hop++; buzz.yes(); confetti.burst(60) }
            picked != null -> { wobble++; buzz.no() }
        }
    }
    // The question card, dealt in; disputes stamp it.
    val deal = remember { Animatable(if (still || reveal) 1f else 0f) }
    LaunchedEffect(Unit) { deal.animateTo(1f, spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMediumLow)) }
    var seen by remember { mutableIntStateOf(g.disputes.size) }
    val stamps = remember { mutableStateListOf<Int>() }
    LaunchedEffect(g.disputes.size) {
        if (g.disputes.size > seen) { stamps += g.disputes.size; seen = g.disputes.size; onJolt(); buzz.thud() }
    }
    Box(Modifier.fillMaxWidth().graphicsLayer {
        alpha = deal.value.coerceIn(0f, 1f); translationY = (1 - deal.value) * -30 * density; rotationZ = (1 - deal.value) * -4
    }.clip(RoundedCornerShape(16.dp))) {
        Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLowest, RoundedCornerShape(16.dp)).padding(14.dp)) {
            val pts = (TriviaGame.POINTS.getOrElse(q.difficulty) { 0 }) * (if (g.final) 2 else 1)
            Text("${DIFFICULTY.getOrElse(q.difficulty) { "" }} · $pts points", fontFamily = font, fontSize = 13.sp,
                color = when (q.difficulty) { 0 -> BrandColors.Green; 1 -> Ochre; else -> BrandColors.Red })
            Text(q.text, style = MaterialTheme.typography.titleLarge.copy(fontFamily = FontFamily.Default, fontWeight = FontWeight.Bold, letterSpacing = 0.sp))
        }
        stamps.forEach { n -> key(n) { Stamp(if (n > 1) "Disputed ×$n" else "Disputed", font, BrandColors.Red, Modifier.align(Alignment.Center), tilt = -14f + (n * 7 % 10)) } }
    }
    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            q.choices.forEachIndexed { i, c ->
                val right = reveal && i == g.correct
                val wrong = reveal && i == picked && i != g.correct
                val dim = reveal && !right && !wrong
                val chosen = !reveal && i == picked
                val accent = when { right -> BrandColors.Green; wrong -> BrandColors.Red; chosen -> BrandColors.Blue; else -> null }
                // Right bounces, wrong shakes.
                val fx = remember { Animatable(0f) }
                LaunchedEffect(reveal) {
                    if (!reveal || still) return@LaunchedEffect
                    if (right) fx.animateTo(0f, keyframes { durationMillis = 700; 0.06f at 240; 0f at 700 })
                    if (wrong) fx.animateTo(0f, keyframes { durationMillis = 500; -8f at 100; 7f at 200; -5f at 300; 3f at 400; 0f at 500 })
                }
                Tile(i, still || reveal, !reveal && picked == null, {
                    mine = i; buzz.tap(); answer(i)
                }, accent ?: MaterialTheme.colorScheme.outlineVariant, accent?.copy(alpha = 0.15f) ?: MaterialTheme.colorScheme.surfaceContainerLowest,
                    Modifier.alpha(if (dim) 0.45f else 1f).graphicsLayer {
                        if (right) { scaleX = 1f + fx.value; scaleY = scaleX } else translationX = fx.value * density
                    }) {
                    Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(26.dp).background(accent ?: MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(8.dp)),
                                contentAlignment = Alignment.Center) {
                                Text("ABCD".getOrElse(i) { ' ' }.toString(), fontFamily = font, fontSize = 14.sp,
                                    color = if (accent != null) Color.White else MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text(c, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 10.dp))
                        }
                        val who = if (reveal) g.picks.filterValues { it == i }.keys.toList() else emptyList()
                        if (who.isNotEmpty()) FlowRow(Modifier.padding(start = 36.dp, top = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            who.forEach { id ->
                                Text(g.names[id] ?: "?", style = MaterialTheme.typography.labelSmall, color = Color.White,
                                    modifier = Modifier.background(colorOf(id), CircleShape).padding(horizontal = 8.dp, vertical = 1.dp))
                            }
                        }
                    }
                }
            }
        }
        val pose = when {
            !reveal -> if (picked != null) Pose.SMUG else Pose.THINK
            gained != null -> Pose.CHEER
            picked != null -> Pose.FACEPALM
            else -> Pose.SHRUG
        }
        Slackling(myColor, pose, Modifier.width(54.dp), hop = hop, wobble = wobble)
    }
    // How it went.
    Box(Modifier.fillMaxWidth().heightIn(min = 30.dp), contentAlignment = Alignment.Center) {
        when {
            reveal && gained != null -> Row(verticalAlignment = Alignment.CenterVertically) {
                val shown = rememberCountUp(gained, 700)
                Text("Right! +$shown", fontFamily = font, fontSize = 20.sp, color = BrandColors.Green)
                val streak = g.streaks[me] ?: 0
                if (streak >= 2) {
                    Icon(Glyphs.Flame, null, tint = Color(0xFFE8710A), modifier = Modifier.padding(start = 8.dp).size(18.dp).flicker(still))
                    Text("$streak in a row", fontFamily = font, fontSize = 15.sp, color = Color(0xFFE8710A))
                }
            }
            reveal && picked != null -> Text("Not this time.", fontFamily = font, fontSize = 20.sp, color = BrandColors.Red)
            reveal -> Text("Time's up.", fontFamily = font, fontSize = 20.sp)
            picked != null -> Text("Locked in. ${g.answered.size} answered so far.", fontFamily = font, fontSize = 18.sp)
            else -> Text("${g.answered.size} answered so far.", fontFamily = font, fontSize = 18.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (reveal) {
        Announcer(g.quip, Pose.SMUG)
        OutlinedButton(onClick = { buzz.tap(); dispute() }, enabled = me !in g.disputes, border = BorderStroke(2.dp, BrandColors.Red.copy(alpha = if (me in g.disputes) 0.4f else 1f)),
            modifier = Modifier.fillMaxWidth().height(48.dp)) {
            Text("I dispute this", fontFamily = font, fontSize = 16.sp, color = BrandColors.Red.copy(alpha = if (me in g.disputes) 0.5f else 1f))
        }
    }
}

@Composable
internal fun Modifier.flicker(still: Boolean): Modifier {
    if (still) return this
    var t by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) { while (true) withFrameNanos { t = it } }
    return graphicsLayer { val v = sin(t / 1e9 * 10).toFloat(); scaleX = 1f + v * 0.06f; scaleY = scaleX; rotationZ = v * 4f }
}

/** A number that counts up to [to], slot-machine style. */
@Composable
internal fun rememberCountUp(to: Int, ms: Int, from: Int = 0): Int {
    val still = rememberReducedMotion()
    val a = remember { Animatable(if (still) to.toFloat() else from.toFloat()) }
    LaunchedEffect(to) { a.animateTo(to.toFloat(), tween(ms, easing = FastOutSlowInEasing)) }
    return a.value.toInt()
}

/** Everyone as a character on a race track, as far along as their score; the scores count up as they run. */
@Composable
private fun Race(g: GameState, me: String, font: FontFamily, colorOf: (String) -> Color, big: Boolean) = Race(g.scores, g.names, me, font, colorOf, big)

/** Everyone as a character on a race track, as far along as their score; the scores count up as they run. */
@Composable
internal fun Race(scores: Map<String, Int>, names: Map<String, String>, me: String, font: FontFamily, colorOf: (String) -> Color, big: Boolean) {
    val rows = scores.entries.sortedByDescending { it.value }.take(if (big) 12 else 5)
    if (rows.isEmpty()) return
    val top = max(1, rows.first().value)
    val still = rememberReducedMotion()
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        rows.forEachIndexed { i, (id, pts) ->
            val go = remember { Animatable(if (still) 1f else 0f) }
            var arrived by remember { mutableStateOf(still) }
            LaunchedEffect(Unit) { delay(150L + i * 90); go.animateTo(1f, tween(1200, easing = FastOutSlowInEasing)); arrived = true }
            Row(verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().background(if (id == me) BrandColors.Blue.copy(alpha = 0.12f) else Color.Transparent, RoundedCornerShape(10.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp)) {
                Text("${i + 1}", fontFamily = font, fontSize = 16.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(20.dp))
                BoxWithConstraints(Modifier.weight(1f).height(46.dp)) {
                    val track = maxWidth - 32.dp
                    val dash = MaterialTheme.colorScheme.outlineVariant
                    Canvas(Modifier.fillMaxWidth().height(2.dp).align(Alignment.BottomStart)) {
                        drawLine(dash, Offset(0f, 0f), Offset(size.width, 0f), 2f * density,
                            pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(6f * density, 5f * density)))
                    }
                    val leader = i == 0 && pts > 0
                    Slackling(colorOf(id), if (arrived && leader) Pose.CHEER else Pose.IDLE,
                        Modifier.width(32.dp).align(Alignment.BottomStart).offset(x = track * (pts.toFloat() / top) * go.value),
                        hop = if (arrived && leader) 1 else 0, running = !arrived)
                }
                Text(names[id] ?: "?", style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    fontWeight = if (id == me) FontWeight.Bold else FontWeight.Normal, modifier = Modifier.widthIn(max = 90.dp).padding(horizontal = 6.dp))
                Text("${(pts * go.value).toInt()}", fontFamily = font, fontSize = 18.sp, textAlign = TextAlign.End, modifier = Modifier.width(44.dp))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Lobby(
    g: GameState, me: String, mayStart: Boolean, font: FontFamily, colorOf: (String) -> Color, confetti: ConfettiState, still: Boolean,
    start: (Int, Int) -> Unit,
) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Logo(font, 36.sp, Modifier.padding(top = 4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(vertical = 6.dp)) {
            listOf(BrandColors.Blue to Pose.WAVE, BrandColors.Green to Pose.THINK, BrandColors.Red to Pose.CHEER, BrandColors.Yellow to Pose.SMUG)
                .forEach { (c, p) -> Slackling(c, p, Modifier.width(58.dp)) }
        }
        Text("Everyone answers on their own screen. Quick right answers score more, harder questions are worth more, " +
            "and the last round counts double. The video keeps playing, and nobody has to play.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    }
    // The game that just finished: the announcer's last word, confetti in the winner's colors, and the awards.
    if (g.gameId.isNotEmpty() && g.awards.isNotEmpty()) {
        val winnerColors = g.winners.map(colorOf)
        LaunchedEffect(g.gameId) { if (g.winners.isNotEmpty() && confetti.celebrated != g.gameId) { confetti.celebrated = g.gameId; confetti.burst(160, winnerColors + Gold + Color.White) } }
        Announcer(g.quip, Pose.POINT)
        Text("Awards", fontFamily = font, fontSize = 18.sp)
        g.awards.forEachIndexed { i, a ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth().popIn(i * 2, still)
                    .background(if (a.kind == AwardKind.CHAMPION) Gold.copy(alpha = 0.28f) else MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(14.dp))
                    .padding(start = 6.dp, end = 12.dp, top = 6.dp, bottom = 6.dp)) {
                Slackling(colorOf(a.nodeId), AWARD_POSE[a.kind] ?: Pose.IDLE, Modifier.width(44.dp))
                Column(Modifier.weight(1f)) {
                    Text(a.title, fontFamily = font, fontSize = 17.sp)
                    Text(g.names[a.nodeId] ?: "?", style = MaterialTheme.typography.titleSmall, fontWeight = if (a.nodeId == me) FontWeight.Bold else FontWeight.SemiBold)
                    Text(a.line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
    if (mayStart) {
        var length by rememberSaveable { mutableIntStateOf(1) }
        val lengths = listOf("Quick" to (2 to 3), "Standard" to (3 to 5), "Long" to (5 to 6))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            lengths.forEachIndexed { i, (label, rp) ->
                val text = "$label · ${rp.first}×${rp.second}"
                if (i == length) Button(onClick = { length = i }, shapes = ButtonDefaults.shapes(), modifier = Modifier.weight(1f).height(48.dp)) { FitText(text) }
                else OutlinedButton(onClick = { length = i }, shapes = ButtonDefaults.shapes(), modifier = Modifier.weight(1f).height(48.dp)) { FitText(text) }
            }
        }
        Button(onClick = { lengths[length].second.let { start(it.first, it.second) } }, shapes = ButtonDefaults.shapes(),
            modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("Start Trivial Dispute", fontFamily = font, fontSize = 20.sp) }
    } else {
        Text("A moderator can start a game.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    DailyBoard(g.daily, me, font)
    Text("Questions from the Open Trivia Database (opentdb.com), CC BY-SA 4.0.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun DailyBoard(d: Daily, me: String, font: FontFamily) {
    if (d.points.isEmpty()) return
    Spacer(Modifier.height(4.dp))
    Text("Today's board", fontFamily = font, fontSize = 18.sp)
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(12.dp)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        d.points.entries.sortedByDescending { it.value }.take(10).forEachIndexed { i, (id, pts) ->
            val wins = d.wins[id] ?: 0
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${i + 1}", fontFamily = font, fontSize = 15.sp, modifier = Modifier.width(26.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(d.names[id] ?: "?", modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    fontWeight = if (id == me) FontWeight.Bold else FontWeight.Normal)
                if (wins > 0) Text("$wins ${if (wins == 1) "win" else "wins"}  ", style = MaterialTheme.typography.labelMedium, color = Ochre)
                Text("$pts", fontFamily = font, fontSize = 16.sp)
            }
        }
        Text("Resets at midnight.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// ------------------------------------------------------------------ confetti

private class Particle(var x: Float, var y: Float, var vx: Float, var vy: Float, var r: Float, val vr: Float, val s: Float, val c: Color, val round: Boolean)

/** Bursts of confetti over the tab: physics, spin, and gone in three seconds. */
internal class ConfettiState {
    val bursts = mutableStateListOf<Pair<Long, List<Color>>>()
    var celebrated: String? = null
    private var n = 0L
    fun burst(count: Int, colors: List<Color> = listOf(BrandColors.Blue, BrandColors.Green, BrandColors.Red, BrandColors.Yellow)) {
        bursts += (++n * 1000 + count) to colors
    }
}

@Composable
internal fun Confetti(state: ConfettiState, modifier: Modifier) {
    if (rememberReducedMotion()) return
    state.bursts.toList().forEach { b ->
        key(b.first) {
            var t by remember { mutableLongStateOf(0L) }
            val parts = remember { mutableListOf<Particle>() }
            var started by remember { mutableLongStateOf(0L) }
            LaunchedEffect(Unit) {
                while (true) {
                    withFrameNanos { now -> if (started == 0L) started = now; t = now }
                    if ((t - started) / 1e9 > 3.2) { state.bursts.remove(b); break }
                }
            }
            Canvas(modifier) {
                val w = size.width; val h = size.height
                if (parts.isEmpty()) {
                    val r = Random(b.first)
                    repeat((b.first % 1000).toInt()) {
                        parts += Particle(w * (0.2f + r.nextFloat() * 0.6f), h * 0.35f, (r.nextFloat() - 0.5f) * w * 0.02f, -h * (0.012f + r.nextFloat() * 0.02f),
                            r.nextFloat() * PI.toFloat(), (r.nextFloat() - 0.5f) * 0.4f, (4f + r.nextFloat() * 6f) * density, b.second[r.nextInt(b.second.size)], r.nextFloat() < 0.3f)
                    }
                }
                val secs = if (started == 0L) 0f else (t - started) / 1e9f
                val fade = (1f - (secs - 2f).coerceAtLeast(0f)).coerceIn(0f, 1f)
                for (p in parts) {
                    p.vy += h * 0.0009f; p.vx *= 0.99f; p.x += p.vx; p.y += p.vy; p.r += p.vr
                    rotate(p.r * 180f / PI.toFloat(), Offset(p.x, p.y)) {
                        if (p.round) drawCircle(p.c.copy(alpha = fade), p.s / 2, Offset(p.x, p.y))
                        else drawRect(p.c.copy(alpha = fade), Offset(p.x - p.s / 2, p.y - p.s / 4), Size(p.s, p.s / 2))
                    }
                }
            }
        }
    }
}


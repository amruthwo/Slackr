// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import io.github.amruthwo.slackr.core.ProfileColor
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

// ------------------------------------------------------------------ the cast: Slackr's pinwheel people, with faces
//
// The four little people from the app icon, as characters that react: a round head floating over a rounded body,
// poseable arms, and a face. Drawn from shapes (no image files), with the same numbers as cast.js in the browser,
// so they look and move the same everywhere. Coordinates are in a 100 × 140 box with the feet at the bottom.

enum class Pose { IDLE, WAVE, THINK, SMUG, CHEER, FACEPALM, SHRUG, SAD, TROPHY, POINT }

private enum class Eyes { OPEN, HAPPY, CLOSED, WIDE }
private enum class Mouth { SMILE, GRIN, O, FLAT, FROWN, SMIRK }

/** Arm angles in degrees from hanging straight down; positive swings away from the body. Upper arm, then forearm. */
private data class Look(val l: Pair<Float, Float>, val r: Pair<Float, Float>, val eyes: Eyes, val mouth: Mouth,
    val lookX: Float = 0f, val lookY: Float = 0f, val blush: Boolean = false)

private fun look(p: Pose) = when (p) {
    Pose.IDLE -> Look(12f to 4f, 12f to 4f, Eyes.OPEN, Mouth.SMILE)
    Pose.WAVE -> Look(12f to 4f, 120f to 165f, Eyes.OPEN, Mouth.GRIN, blush = true)
    Pose.THINK -> Look(12f to 4f, 150f to -113f, Eyes.OPEN, Mouth.FLAT, lookX = 2f, lookY = -2.5f)
    Pose.SMUG -> Look(-35f to -100f, -35f to -100f, Eyes.CLOSED, Mouth.SMIRK)
    Pose.CHEER -> Look(130f to 160f, 130f to 160f, Eyes.HAPPY, Mouth.GRIN, blush = true)
    Pose.FACEPALM -> Look(12f to 4f, -165f to -165f, Eyes.CLOSED, Mouth.FROWN)
    Pose.SHRUG -> Look(70f to 150f, 70f to 150f, Eyes.OPEN, Mouth.FLAT, lookY = -1f)
    Pose.SAD -> Look(5f to 0f, 5f to 0f, Eyes.OPEN, Mouth.FROWN, lookY = 2.5f)
    Pose.TROPHY -> Look(140f to 165f, 150f to 165f, Eyes.HAPPY, Mouth.GRIN, blush = true)
    Pose.POINT -> Look(12f to 4f, 60f to 80f, Eyes.WIDE, Mouth.O, lookX = 2.5f)
}

fun ProfileColor.castColor(): Color = when (this) {
    ProfileColor.BLUE -> BrandColors.Blue
    ProfileColor.GREEN -> BrandColors.Green
    ProfileColor.RED -> BrandColors.Red
    ProfileColor.YELLOW -> BrandColors.Yellow
    ProfileColor.SLATE -> BrandColors.Slate
    ProfileColor.SAND -> BrandColors.Sand
}

private val INK = Color(0xFF1D1D1F)

/**
 * One of the cast, in [color], striking [pose]. It breathes, blinks and (for some poses) moves on its own; [hop]
 * makes it jump for joy once each time it changes, and [wobble] shakes it (wrong answer). [running] moves its legs.
 */
@Composable
fun Slackling(color: Color, pose: Pose, modifier: Modifier = Modifier, hop: Int = 0, wobble: Int = 0, running: Boolean = false,
              still: Boolean = rememberReducedMotion()) {
    var now by remember { mutableLongStateOf(0L) }
    var hopAt by remember { mutableLongStateOf(-1L) }
    var wobbleAt by remember { mutableLongStateOf(-1L) }
    LaunchedEffect(hop) { if (hop > 0) hopAt = withFrameNanos { it } }
    LaunchedEffect(wobble) { if (wobble > 0) wobbleAt = withFrameNanos { it } }
    if (!still) LaunchedEffect(Unit) { while (true) withFrameNanos { now = it } }
    val seed = remember { (Math.random() * 10_000).toLong() * 1_000_000 }
    Canvas(modifier.aspectRatio(100f / 140f)) {
        val t = (now + seed) / 1e9f
        val hopT = if (hopAt > 0 && now > 0) (now - hopAt) / 1e9f else 9f
        val wobT = if (wobbleAt > 0 && now > 0) (now - wobbleAt) / 1e9f else 9f
        drawSlackling(color, pose, if (still) 0f else t, hopT, wobT, running && !still)
    }
}

/** Draws the character into the whole of this scope (100 × 140 units, scaled). [t] seconds drive the idle motion. */
fun DrawScope.drawSlackling(color: Color, pose: Pose, t: Float, hopT: Float = 9f, wobbleT: Float = 9f, running: Boolean = false) {
    val k = size.width / 100f
    val lk = look(pose)
    // Breathing, a jump (squash, leap, land) and a shake.
    val breathe = sin(t * 2.4f) * 0.015f
    var lift = 0f; var squash = 1f
    if (hopT < 0.6f) {
        val p = hopT / 0.6f
        lift = (sin(p * PI.toFloat()) * 26f).coerceAtLeast(0f)
        squash = when { p < 0.12f -> 1f - p * 1.2f; p > 0.88f -> 1f - (1f - p) * 1.2f; else -> 1.06f }
    }
    val shake = if (wobbleT < 0.5f) sin(wobbleT * 50f) * 9f * (1f - wobbleT / 0.5f) else 0f
    val blink = ((t % 3.7f) < 0.12f)
    // Arms that move on their own: cheering pumps, waving waves.
    val pump = when (pose) { Pose.CHEER -> sin(t * 9f) * 12f; Pose.WAVE -> sin(t * 8f) * 18f; else -> 0f }
    scale(k, k, pivot = Offset.Zero) {
        translate(0f, 140f - 120f - lift) {
            rotate(shake, pivot = Offset(50f, 116f)) {
                scale(1f / squash + breathe * 0.5f, squash + breathe, pivot = Offset(50f, 116f)) {
                    figure(color, pose, lk, blink, pump, if (running) t else null)
                }
            }
        }
    }
}

private fun DrawScope.figure(color: Color, pose: Pose, lk: Look, blink: Boolean, pump: Float, runT: Float?) {
    val outline = Color.White
    val shade = lerpColor(color, Color.Black, 0.18f)
    // Legs (running swings them).
    val swing = if (runT != null) sin(runT * 16f) * 22f else 0f
    fun leg(x: Float, a: Float) {
        val r = a * PI.toFloat() / 180f
        val end = Offset(x + sin(r) * 15f, 99f + cos(r) * 15f)
        line(Offset(x, 99f), end, 9f, shade, outline)
    }
    leg(43f, swing); leg(57f, -swing)
    // Body: a rounded capsule, then the sticker's white edge.
    val body = Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(33f, 53f, 67f, 102f, 17f, 17f)) }
    drawPath(body, outline, style = Stroke(6f))
    drawPath(body, color)
    // Arms behind the face for most poses; the facepalm's and the thinker's hand go over it.
    val overFace = pose == Pose.FACEPALM || pose == Pose.THINK || pose == Pose.TROPHY
    fun arm(side: Int, a: Pair<Float, Float>, extra: Float) {
        val sx = if (side < 0) 36f else 64f
        val up = (a.first + extra) * PI.toFloat() / 180f
        val fo = (a.second + extra) * PI.toFloat() / 180f
        val elbow = Offset(sx + side * sin(up) * 16f, 63f + cos(up) * 16f)
        val hand = Offset(elbow.x + side * sin(fo) * 15f, elbow.y + cos(fo) * 15f)
        line(Offset(sx, 63f), elbow, 9f, color, outline)
        line(elbow, hand, 9f, color, outline)
        drawCircle(outline, 7.5f, hand); drawCircle(color, 5.5f, hand)
        if (pose == Pose.TROPHY && side > 0) trophy(hand)
    }
    val leftPump = if (pose == Pose.CHEER) pump else 0f
    if (!overFace) { arm(-1, lk.l, leftPump); arm(1, lk.r, pump) }
    // Head with the sticker edge.
    val head = Offset(50f, 30f)
    drawCircle(outline, 22f, head)
    drawCircle(color, 19f, head)
    face(lk, blink)
    if (overFace) { arm(-1, lk.l, 0f); arm(1, lk.r, 0f) }
}

private fun DrawScope.face(lk: Look, blink: Boolean) {
    val eyes = if (blink && lk.eyes == Eyes.OPEN) Eyes.CLOSED else lk.eyes
    for (x in listOf(43f, 57f)) {
        val c = Offset(x, 27f)
        when (eyes) {
            Eyes.OPEN, Eyes.WIDE -> {
                val w = if (eyes == Eyes.WIDE) 6.2f else 5f
                drawOval(Color.White, Offset(c.x - w, c.y - w * 1.2f), Size(w * 2, w * 2.4f))
                drawCircle(INK, if (eyes == Eyes.WIDE) 2.4f else 2.8f, Offset(c.x + lk.lookX, c.y + lk.lookY + 0.5f))
                drawCircle(Color.White, 0.9f, Offset(c.x + lk.lookX + 1f, c.y + lk.lookY - 0.6f))
            }
            Eyes.HAPPY -> drawArc(INK, 200f, 140f, false, Offset(c.x - 4.5f, c.y - 2f), Size(9f, 8f), style = Stroke(2.4f, cap = StrokeCap.Round))
            Eyes.CLOSED -> drawLine(INK, Offset(c.x - 4f, c.y + 1f), Offset(c.x + 4f, c.y + 1f), 2.4f, StrokeCap.Round)
        }
    }
    if (lk.blush) {
        drawOval(Color(0x55FF6B8B), Offset(35f, 33f), Size(7f, 4f))
        drawOval(Color(0x55FF6B8B), Offset(58f, 33f), Size(7f, 4f))
    }
    val m = Path()
    when (lk.mouth) {
        Mouth.SMILE -> { m.moveTo(45f, 37f); m.quadraticTo(50f, 41.5f, 55f, 37f); drawPath(m, INK, style = Stroke(2.2f, cap = StrokeCap.Round)) }
        Mouth.GRIN -> {
            m.moveTo(43.5f, 36f); m.quadraticTo(50f, 47f, 56.5f, 36f); m.close()
            drawPath(m, INK)
            drawOval(Color(0xFFFF7A8A), Offset(47f, 40.5f), Size(6f, 3.4f))
        }
        Mouth.O -> drawOval(INK, Offset(47.5f, 36f), Size(5f, 6f))
        Mouth.FLAT -> drawLine(INK, Offset(46f, 38f), Offset(54f, 38f), 2.2f, StrokeCap.Round)
        Mouth.FROWN -> { m.moveTo(45f, 40f); m.quadraticTo(50f, 35.5f, 55f, 40f); drawPath(m, INK, style = Stroke(2.2f, cap = StrokeCap.Round)) }
        Mouth.SMIRK -> { m.moveTo(45f, 38.5f); m.quadraticTo(51f, 40.5f, 56f, 36f); drawPath(m, INK, style = Stroke(2.2f, cap = StrokeCap.Round)) }
    }
}

private fun DrawScope.trophy(hand: Offset) {
    val gold = Color(0xFFF5B82E); val deep = Color(0xFFC98A12)
    val cx = hand.x; val top = hand.y - 24f
    val cup = Path().apply {
        moveTo(cx - 10f, top); lineTo(cx + 10f, top)
        quadraticTo(cx + 10f, top + 13f, cx, top + 15f); quadraticTo(cx - 10f, top + 13f, cx - 10f, top); close()
    }
    drawPath(cup, Color.White, style = Stroke(4f))
    drawArc(deep, 90f, 180f, false, Offset(cx - 15f, top + 1f), Size(10f, 9f), style = Stroke(2.5f))
    drawArc(deep, -90f, 180f, false, Offset(cx + 5f, top + 1f), Size(10f, 9f), style = Stroke(2.5f))
    drawPath(cup, gold)
    drawRect(deep, Offset(cx - 2f, top + 14f), Size(4f, 6f))
    drawRect(gold, Offset(cx - 6f, top + 19.5f), Size(12f, 4f))
    drawCircle(Color.White.copy(alpha = 0.7f), 2f, Offset(cx - 4.5f, top + 4f))
}

private fun DrawScope.line(a: Offset, b: Offset, w: Float, color: Color, outline: Color) {
    drawLine(outline, a, b, w + 4f, StrokeCap.Round)
    drawLine(color, a, b, w, StrokeCap.Round)
}

private fun lerpColor(a: Color, b: Color, f: Float) = androidx.compose.ui.graphics.lerp(a, b, f)

/** Set to true to hold everything still (screenshots); null follows the system setting. */
val LocalReducedMotion = androidx.compose.runtime.staticCompositionLocalOf<Boolean?> { null }

/** Honors the system's "remove animations" setting: the cast holds still and effects are skipped. */
@Composable
fun rememberReducedMotion(): Boolean {
    LocalReducedMotion.current?.let { return it }
    val context = androidx.compose.ui.platform.LocalContext.current
    val mine by io.github.amruthwo.slackr.Prefs.reduceMotion.collectAsState()
    val system = remember {
        android.provider.Settings.Global.getFloat(context.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
    return mine || system
}

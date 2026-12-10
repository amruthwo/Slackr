// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.draw.scale
import androidx.compose.ui.Alignment
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.getValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialShapes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import kotlinx.coroutines.delay

// ------------------------------------------------------------------ M3 Expressive bits shared across screens

/** Material's shape library, morphing from one to the next with a spring, slowly turning: for hero moments. */
@Composable
fun MorphingBlob(color: Color, modifier: Modifier = Modifier, shapes: List<RoundedPolygon> = listOf(
    MaterialShapes.Cookie9Sided, MaterialShapes.Clover4Leaf, MaterialShapes.SoftBurst, MaterialShapes.Cookie12Sided, MaterialShapes.Flower,
)) {
    val still = rememberReducedMotion()
    val morphs = remember(shapes) { shapes.indices.map { Morph(shapes[it], shapes[(it + 1) % shapes.size]) } }
    val step = remember { Animatable(0f) }
    LaunchedEffect(still) {
        if (still) return@LaunchedEffect
        while (true) {
            delay(1_800)
            val target = step.value.toInt() + 1f
            step.animateTo(target, spring(dampingRatio = 0.55f, stiffness = 60f))
        }
    }
    val spin = if (still) 0f else rememberInfiniteTransition(label = "spin")
        .animateFloat(0f, 360f, infiniteRepeatable(tween(40_000, easing = LinearEasing), RepeatMode.Restart), label = "angle").value
    Canvas(modifier) {
        val i = step.value.toInt()
        val f = (step.value - i).coerceIn(0f, 1.2f)
        val path = morphs[i % morphs.size].toPath(f.coerceIn(0f, 1f))
        rotate(spin) { drawPath(path.scaled(size.width, size.height), color) }
    }
}

/** The morph at [progress] as a path in its own unit box. */
fun Morph.toPath(progress: Float): Path {
    val p = Path()
    var first = true
    for (c in asCubics(progress)) {
        if (first) { p.moveTo(c.anchor0X, c.anchor0Y); first = false }
        p.cubicTo(c.control0X, c.control0Y, c.control1X, c.control1Y, c.anchor1X, c.anchor1Y)
    }
    p.close()
    return p
}

/** Fits a path from Material's unit box (0..1) into [w] × [h]. */
fun Path.scaledTo(w: Float, h: Float): Path = scaled(w, h)

private fun Path.scaled(w: Float, h: Float): Path {
    val m = androidx.compose.ui.graphics.Matrix()
    m.scale(w, h)
    return Path().also { it.addPath(this); it.transform(m) }
}


/** A slider track whose played part is a wave while [moving] (it settles flat, springily, when paused). */
@Composable
fun WavyTrack(fraction: Float, moving: Boolean, active: Color = BrandColors.Blue, inactive: Color = Color.White.copy(alpha = 0.3f)) {
    val still = rememberReducedMotion()
    val amp by androidx.compose.animation.core.animateFloatAsState(if (moving && !still) 1f else 0f, spring(dampingRatio = 0.5f, stiffness = 200f), label = "amp")
    val phase = if (still) 0f else rememberInfiniteTransition(label = "wave")
        .animateFloat(0f, (2 * Math.PI).toFloat(), infiniteRepeatable(tween(1_000, easing = LinearEasing)), label = "phase").value
    Canvas(Modifier.fillMaxWidth().height(16.dp)) {
        val y = size.height / 2
        val x = size.width * fraction.coerceIn(0f, 1f)
        val stroke = 4.dp.toPx()
        val gap = 6.dp.toPx()
        // Unplayed: straight, after a little gap for the thumb.
        if (x + gap < size.width) drawLine(inactive, Offset(x + gap, y), Offset(size.width, y), stroke, androidx.compose.ui.graphics.StrokeCap.Round)
        if (x - gap > 0) {
            val wave = Path()
            val a = 3.dp.toPx() * amp
            val len = 28.dp.toPx()
            var px = 0f
            wave.moveTo(0f, y)
            while (px <= x - gap) {
                wave.lineTo(px, y + kotlin.math.sin(px / len * 2 * Math.PI.toFloat() - phase) * a)
                px += 2f
            }
            drawPath(wave, active, style = androidx.compose.ui.graphics.drawscope.Stroke(stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round))
        }
    }
}

/** One entry of a [TabGroup]. */
data class TabEntry(val icon: androidx.compose.ui.graphics.vector.ImageVector, val label: String, val color: Color, val badge: String? = null)

/**
 * The panel's tabs as an M3 Expressive button group: round tonal pills that squash their neighbours when pressed;
 * the chosen one fills with its own brand color, morphs to a squarer shape, grows and shows its name.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun TabGroup(entries: List<TabEntry>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val still = rememberReducedMotion()
    androidx.compose.material3.ButtonGroup(
        overflowIndicator = {},
        modifier = modifier,
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp),
    ) {
        entries.forEachIndexed { i, e ->
            customItem(buttonGroupContent = {
                val on = i == selected
                val source = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                val w by androidx.compose.animation.core.animateFloatAsState(if (on) 2.2f else 1f,
                    if (still) androidx.compose.animation.core.snap() else spring(dampingRatio = 0.6f, stiffness = 380f), label = "w")
                // Yellow is too light for white text: it gets a dark brown instead.
                val ink = if (e.color == BrandColors.Yellow) Color(0xFF3D2B00) else Color.White
                androidx.compose.material3.BadgedBox(
                    badge = {
                        if (e.badge != null) androidx.compose.material3.Badge(containerColor = BrandColors.Red, contentColor = Color.White) {
                            if (e.badge.isNotEmpty()) androidx.compose.material3.Text(e.badge)
                        }
                    },
                    modifier = Modifier.weight(w).animateWidth(source),
                ) {
                    androidx.compose.material3.ToggleButton(
                        checked = on, onCheckedChange = { onSelect(i) },
                        interactionSource = source,
                        // Round when idle, squarer when chosen, squarest while pressed: the shape morphs between them.
                        shapes = androidx.compose.material3.ToggleButtonShapes(
                            shape = androidx.compose.foundation.shape.CircleShape,
                            pressedShape = androidx.compose.foundation.shape.RoundedCornerShape(10.dp),
                            checkedShape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp)),
                        colors = androidx.compose.material3.ToggleButtonDefaults.colors(
                            containerColor = e.color.copy(alpha = 0.16f), contentColor = e.color,
                            checkedContainerColor = e.color, checkedContentColor = ink),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp),
                        modifier = Modifier.fillMaxWidth().height(48.dp).semantics { contentDescription = e.label },
                    ) {
                        androidx.compose.material3.Icon(e.icon, null, Modifier.size(22.dp))
                        androidx.compose.animation.AnimatedVisibility(on,
                            enter = androidx.compose.animation.fadeIn() + androidx.compose.animation.expandHorizontally(),
                            exit = androidx.compose.animation.fadeOut() + androidx.compose.animation.shrinkHorizontally()) {
                            FitText(e.label, style = MaterialTheme.typography.titleSmall.copy(fontFamily = ShowFont),
                                modifier = Modifier.padding(start = 6.dp))
                        }
                    }
                }
            }, menuContent = {})
        }
    }
}

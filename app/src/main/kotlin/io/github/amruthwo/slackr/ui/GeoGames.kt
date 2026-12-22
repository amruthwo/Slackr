// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.ui

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.amruthwo.slackr.core.PlayAction
import io.github.amruthwo.slackr.core.PlayCmd
import io.github.amruthwo.slackr.core.PlayPhase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

// ------------------------------------------------------------------ the geography games (core Play.kt)
//
// Pinpointless (find the city on a globe with no borders or labels) and Red Flags (whose flag?), the same as play.js
// and globe.js in the browser. The earth's picture (web/earth, drawn by EarthGlobe.kt), the drawn land that stands in for it
// (web/globe.json) and the flags (web/flags) come from the web client's assets, so there's one copy of each.

private const val RAD = PI / 180

/** A pin on the globe. */
internal class GeoPin(val lat: Double, val lon: Double, val color: Color)

/** The land, as rings of x, y, z on the unit sphere: Natural Earth's, cut into 30-degree pieces by tools/geo/build_geo.py. */
internal object GlobeLand {
    @Volatile var rings: List<FloatArray>? = null
        private set

    fun load(context: Context): List<FloatArray> = rings ?: synchronized(this) {
        rings ?: runCatching {
            val g = org.json.JSONObject(context.assets.open("web/globe.json").use { it.readBytes().toString(Charsets.UTF_8) })
            val q = g.getInt("q").toDouble()
            val all = g.getJSONArray("rings")
            List(all.length()) { r ->
                val d = all.getJSONArray(r)
                val n = d.length() / 2
                val out = FloatArray(n * 3)
                var x = 0; var y = 0
                for (i in 0 until n) {
                    x += d.getInt(i * 2); y += d.getInt(i * 2 + 1)
                    val lon = x / q * RAD; val lat = y / q * RAD; val c = cos(lat)
                    out[i * 3] = (c * cos(lon)).toFloat(); out[i * 3 + 1] = (c * sin(lon)).toFloat(); out[i * 3 + 2] = sin(lat).toFloat()
                }
                out
            }
        }.getOrDefault(emptyList()).also { rings = it }
    }
}

/** Which way the globe faces, and how close: kept between rounds, like the browser's. */
private object GlobeView {
    var lat by mutableDoubleStateOf(20.0)
    var lon by mutableDoubleStateOf(10.0)
    var zoom by mutableFloatStateOf(1f)
}

/** What's at [x], [y] (in globe radii from the middle, y up), as latitude and longitude; null off the globe. */
private fun under(x: Double, y: Double): Pair<Double, Double>? {
    if (x * x + y * y > 1) return null
    val sl = sin(GlobeView.lat * RAD); val cl = cos(GlobeView.lat * RAD)
    val z = sqrt(1 - x * x - y * y)
    return asin(z * sl + y * cl) / RAD to wrapLon(GlobeView.lon + atan2(x, z * cl - y * sl) / RAD)
}

private fun globeRadius(w: Float, h: Float) = min(w, h) / 2f * 0.94f * GlobeView.zoom

/** The 90-degree patches of the earth's picture in view on a [w] by [h] canvas, if it's close enough to want the sharp ones. */
private fun sharpInView(w: Float, h: Float): Set<Int> {
    val r = globeRadius(w, h)
    if (r * RAD < Earth.BASE_PER_DEGREE * 1.7) return emptySet()
    val seen = mutableSetOf<Int>()
    for (j in -4..4) for (i in -4..4) {
        val (lat, lon) = under(i * w / 8.0 / r, j * h / 8.0 / r) ?: continue
        seen += ((lon + 180) / 90).toInt().coerceIn(0, 3) + if (lat < 0) 4 else 0
    }
    return seen
}

private fun wrapLon(lon: Double) = ((lon + 540) % 360) - 180
private val Sea = listOf(Color(0xFF7FD8F6), Color(0xFF1E86BD))
private val Land = Color(0xFF5CC98A)

/**
 * The globe: drag to spin it, pinch to zoom, tap ([onTap], latitude and longitude) to drop a pin. [pin] is mine; [pins]
 * are everyone's, each joined to [spot] (the answer) by a line along the great circle. It turns to face [fly] when that
 * changes.
 */
@Composable
internal fun Globe(pin: GeoPin?, pins: List<GeoPin>, spot: GeoPin?, onTap: ((Double, Double) -> Unit)?, fly: GeoPin?, flyZoom: Float,
                   still: Boolean, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val land by produceState(GlobeLand.rings ?: emptyList()) { value = withContext(Dispatchers.IO) { GlobeLand.load(context) } }
    val tap by rememberUpdatedState(onTap)
    LaunchedEffect(fly) {
        val to = fly ?: return@LaunchedEffect
        val lat0 = GlobeView.lat; val lon0 = GlobeView.lon; val z0 = GlobeView.zoom
        val dlon = wrapLon(to.lon - lon0)
        if (still) { GlobeView.lat = to.lat; GlobeView.lon = to.lon; GlobeView.zoom = flyZoom; return@LaunchedEffect }
        animate(0f, 1f, animationSpec = tween(900)) { f, _ ->
            GlobeView.lat = lat0 + (to.lat.coerceIn(-85.0, 85.0) - lat0) * f
            GlobeView.lon = wrapLon(lon0 + dlon * f)
            GlobeView.zoom = z0 + (flyZoom - z0) * f
        }
    }
    var size by remember { mutableStateOf(IntSize.Zero) }
    LaunchedEffect(Unit) { Earth.load(context) }
    DisposableEffect(Unit) { Earth.shown(); onDispose { Earth.hidden() } }
    LaunchedEffect(Unit) {
        // Once it's held still for a moment, the parts in view get their sharper pictures.
        snapshotFlow { if (Earth.ready) sharpInView(size.width.toFloat(), size.height.toFloat()) else emptySet() }
            .collectLatest { if (it.isNotEmpty()) { delay(150); Earth.sharpen(context, it) } }
    }
    val path = remember { Path() }
    Box(modifier.clip(RoundedCornerShape(16.dp))) {
        Canvas(Modifier.fillMaxSize().onSizeChanged { size = it }
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    GlobeView.zoom = (GlobeView.zoom * zoom).coerceIn(1f, 14f)
                    // A drag across the globe's radius turns it about a radian.
                    val perDegree = globeRadius(size.width.toFloat(), size.height.toFloat()) * RAD
                    GlobeView.lon = wrapLon(GlobeView.lon - pan.x / perDegree)
                    GlobeView.lat = (GlobeView.lat + pan.y / perDegree).coerceIn(-85.0, 85.0)
                }
            }
            .pointerInput(Unit) {
                detectTapGestures { o ->
                    val t = tap ?: return@detectTapGestures
                    val r = globeRadius(size.width.toFloat(), size.height.toFloat())
                    under((o.x - size.width / 2.0) / r, -(o.y - size.height / 2.0) / r)?.let { (lat, lon) -> t(lat, lon) }
                }
            }) {
            drawGlobe(land, path, pin, pins, spot)
        }
        Column(Modifier.align(Alignment.BottomEnd).padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("+" to 1.6f, "−" to 1 / 1.6f).forEach { (label, f) ->
                Surface(onClick = { GlobeView.zoom = (GlobeView.zoom * f).coerceIn(1f, 14f) }, shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHighest, shadowElevation = 2.dp, modifier = Modifier.size(40.dp)) {
                    Box(contentAlignment = Alignment.Center) { Text(label, fontSize = 20.sp, fontWeight = FontWeight.Bold) }
                }
            }
        }
    }
}

private fun DrawScope.drawGlobe(land: List<FloatArray>, path: Path, pin: GeoPin?, pins: List<GeoPin>, spot: GeoPin?) {
    val w = size.width; val h = size.height
    val c = Offset(w / 2, h / 2)
    val r = globeRadius(w, h)
    val k = density
    val sl = sin(GlobeView.lat * RAD).toFloat(); val cl = cos(GlobeView.lat * RAD).toFloat()
    val so = sin(GlobeView.lon * RAD).toFloat(); val co = cos(GlobeView.lon * RAD).toFloat()
    // A point on the sphere, turned so z points at us (z < 0 is round the back).
    val out = FloatArray(3)
    fun project(x: Float, y: Float, z: Float) { val u = co * x + so * y; out[0] = -so * x + co * y; out[1] = cl * z - sl * u; out[2] = sl * z + cl * u }
    fun xyz(p: GeoPin): FloatArray { val a = p.lat * RAD; val b = p.lon * RAD; val cc = cos(a); return floatArrayOf((cc * cos(b)).toFloat(), (cc * sin(b)).toFloat(), sin(a).toFloat()) }
    fun at(p: GeoPin): Offset? { val v = xyz(p); project(v[0], v[1], v[2]); return if (out[2] > 0) Offset(c.x + out[0] * r, c.y - out[1] * r) else null }

    // Zoomed in, the globe is bigger than the canvas, and fills it to the corners.
    clipRect {
        drawCircle(Brush.radialGradient(Sea, center = Offset(c.x - r * 0.35f, c.y - r * 0.4f), radius = r * 1.1f), r, c)
        clipPath(Path().apply { addOval(Rect(c, r)) }) {
            if (Earth.ready) drawIntoCanvas { Earth.draw(it.nativeCanvas, w, h, c.x, c.y, r, sl, cl, so, co) }
            else {
                path.reset()
                for (ring in land) {
                    val n = ring.size / 3
                    var seen = false
                    for (i in 0 until n) { project(ring[i * 3], ring[i * 3 + 1], ring[i * 3 + 2]); if (out[2] > 0) { seen = true; break } }
                    if (!seen) continue
                    for (i in 0 until n) {
                        project(ring[i * 3], ring[i * 3 + 1], ring[i * 3 + 2])
                        var x = out[0]; var y = out[1]
                        if (out[2] < 0) { val l = hypot(x, y).takeIf { it > 0 } ?: 1f; x /= l; y /= l } // round the back: out to the rim
                        if (i == 0) path.moveTo(c.x + x * r, c.y - y * r) else path.lineTo(c.x + x * r, c.y - y * r)
                    }
                    path.close()
                }
                drawPath(path, Land)
            }
            // Shade towards the rim, so it reads as a ball.
            drawCircle(Brush.radialGradient(0f to Color.White.copy(alpha = 0.10f), 0.7f to Color.Transparent, 1f to Color(0x59001428),
                center = Offset(c.x - r * 0.3f, c.y - r * 0.35f), radius = r * 1.3f), r, c)
            // Lines from each pin to the answer, along the great circle.
            if (spot != null) {
                val b = xyz(spot)
                for (p in pins) {
                    val a = xyz(p)
                    val om = acos((a[0] * b[0] + a[1] * b[1] + a[2] * b[2]).coerceIn(-1f, 1f))
                    if (om < 1e-4f) continue
                    val line = Path()
                    var drawing = false
                    val steps = max(8, ceil(om / (2 * RAD)).toInt())
                    for (i in 0..steps) {
                        val t = i.toFloat() / steps
                        val s1 = sin((1 - t) * om) / sin(om); val s2 = sin(t * om) / sin(om)
                        project(a[0] * s1 + b[0] * s2, a[1] * s1 + b[1] * s2, a[2] * s1 + b[2] * s2)
                        if (out[2] <= 0) { drawing = false; continue }
                        val px = c.x + out[0] * r; val py = c.y - out[1] * r
                        if (drawing) line.lineTo(px, py) else line.moveTo(px, py)
                        drawing = true
                    }
                    drawPath(line, Color.White.copy(alpha = 0.9f), style = Stroke(2.5f * k, cap = StrokeCap.Round,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(6 * k, 5 * k))))
                }
            }
        }
        // A map pin: a round head on a short stem, its point on the spot.
        fun drawPin(p: GeoPin, big: Boolean) {
            val o = at(p) ?: return
            val pr = (if (big) 10 else 8) * k; val hy = o.y - pr * 2.1f
            drawOval(Color.Black.copy(alpha = 0.3f), Offset(o.x - pr * 0.5f, o.y - pr * 0.2f), androidx.compose.ui.geometry.Size(pr, pr * 0.4f))
            drawPath(Path().apply { moveTo(o.x, o.y); lineTo(o.x - pr * 0.55f, hy + pr * 0.6f); lineTo(o.x + pr * 0.55f, hy + pr * 0.6f); close() }, p.color)
            drawCircle(p.color, pr, Offset(o.x, hy))
            drawCircle(Color.White, pr, Offset(o.x, hy), style = Stroke(2 * k))
            drawCircle(Color.White, pr * 0.3f, Offset(o.x, hy))
        }
        pins.forEach { drawPin(it, false) }
        pin?.let { drawPin(it, true) }
        spot?.let { s ->
            val o = at(s) ?: return@let
            val star = Path().apply {
                for (i in 0 until 10) {
                    val a = -PI / 2 + i * PI / 5; val rr = (if (i % 2 == 1) 5 else 12) * k
                    val x = o.x + cos(a).toFloat() * rr; val y = o.y + sin(a).toFloat() * rr
                    if (i == 0) moveTo(x, y) else lineTo(x, y)
                }
                close()
            }
            drawPath(star, BrandColors.Yellow)
            drawPath(star, Color(0xFF1D1C1D), style = Stroke(2.5f * k, join = StrokeJoin.Round))
        }
        drawCircle(Color(0x59002846), r, c, style = Stroke(1.5f * k))
    }
}

private fun km(k: Int) = String.format(Locale.US, "%,d km", k)

// ------------------------------------------------------------------ Pinpointless

@Composable
internal fun Pinpointless(c: PlayCtx) {
    val p = c.p
    var mine by remember { mutableStateOf<List<Double>?>(null) }
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLowest, RoundedCornerShape(16.dp))
        .padding(horizontal = 14.dp, vertical = 8.dp)) {
        Text(if (c.reveal) "It was" else "Find", fontFamily = c.font, fontSize = 13.sp, color = Ochre)
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(p.prompt, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f, fill = false))
            Text(p.hint, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 2.dp))
        }
    }
    // As big as fits under the header, card and button, so nothing needs scrolling.
    val side = minOf(520.dp, (c.height - if (c.reveal) 330.dp else 290.dp).coerceAtLeast(200.dp))
    val spot = p.spot.takeIf { it.size == 2 }?.let { GeoPin(it[0], it[1], BrandColors.Yellow) }
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        // Wider than it's tall where there's room, for the globe to grow into when you zoom.
        val tall = minOf(side, maxWidth)
        Globe(pin = if (c.reveal) null else mine?.let { GeoPin(it[0], it[1], c.colorOf(c.me)) },
            pins = if (c.reveal) p.pins.map { (id, at) -> GeoPin(at[0], at[1], c.colorOf(id)) } else emptyList(),
            spot = if (c.reveal) spot else null,
            onTap = if (c.reveal || c.acted()) null else { lat, lon ->
                if (!c.acted()) { mine = listOf(lat, lon); c.buzz.tap(); c.cmd(PlayCmd(PlayAction.PLACE, at = listOf(lat, lon))) }
            },
            fly = if (c.reveal) spot else null, flyZoom = 1.4f, still = c.still,
            modifier = Modifier.size(minOf(tall * 1.6f, maxWidth), tall))
    }
    LaunchedEffect(Unit) { if (!c.reveal) GlobeView.zoom = 1f }
    if (c.reveal) {
        val myKm = p.km[c.me]
        val gained = p.gained[c.me] ?: 0
        when {
            myKm != null && gained > 0 -> Status("+$gained · ${km(myKm)} off", BrandColors.Green, celebrate = true, c = c)
            myKm != null -> Status("${km(myKm)} off", BrandColors.Red)
            else -> Status("No pin this time.", BrandColors.Red)
        }
        p.km.entries.sortedBy { it.value }.forEach { (id, k) ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainerLowest)
                    .then(if (id == c.me) Modifier.border(2.dp, BrandColors.Blue, RoundedCornerShape(12.dp)) else Modifier)
                    .padding(horizontal = 10.dp, vertical = 6.dp)) {
                Chips(listOf(id), c)
                Text(km(k), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f), textAlign = TextAlign.End)
                Text("+${p.gained[id] ?: 0}", fontFamily = c.font, fontSize = 17.sp, color = BrandColors.Green, modifier = Modifier.widthIn(min = 44.dp), textAlign = TextAlign.End)
            }
        }
        Announcer(p.quip, Pose.POINT)
    } else {
        Text("Drag to spin, pinch to zoom, tap to drop your pin.", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
        val locked = c.acted()
        Button(onClick = { mine?.let { c.buzz.yes(); c.cmd(PlayCmd(PlayAction.DONE, at = it)) } }, enabled = !locked && mine != null,
            shapes = ButtonDefaults.shapes(), modifier = Modifier.fillMaxWidth().height(48.dp)) {
            FitText(when { locked -> "Locked in"; mine != null -> "Lock in"; else -> "Tap the globe to drop a pin" })
        }
        Status("${p.acted.size} of ${p.players.size.coerceAtLeast(1)} locked in.")
        Announcer(p.quip, Pose.WAVE)
    }
}

// ------------------------------------------------------------------ Red Flags

/** A flag from the web client's assets (400 by 300, a few kilobytes: quick enough to decode as it's shown). */
@Composable
private fun rememberFlag(code: String): ImageBitmap? {
    val context = LocalContext.current
    return remember(code) {
        runCatching { context.assets.open("web/flags/${code.filter { it.isLetter() }}.webp").use { BitmapFactory.decodeStream(it) }?.asImageBitmap() }.getOrNull()
    }
}

@Composable
internal fun RedFlags(c: PlayCtx) {
    val p = c.p
    val flag = rememberFlag(p.prompt)
    // As big as fits above the four answers.
    val tall: Dp = (c.height - 330.dp).coerceIn(110.dp, 255.dp)
    Box(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLowest, RoundedCornerShape(16.dp)).padding(14.dp),
        contentAlignment = Alignment.Center) {
        Box(Modifier.heightIn(max = tall).widthIn(max = tall * 4 / 3).fillMaxWidth().aspectRatio(4 / 3f)
            .shadow(4.dp, RoundedCornerShape(6.dp)).clip(RoundedCornerShape(6.dp)).background(Color.White)) {
            if (flag != null) Image(flag, "A flag", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
        }
    }
    var mine by remember { mutableIntStateOf(-1) }
    val picked = p.picks[c.me] ?: mine.takeIf { it >= 0 }
    TwoUp(p.options) { i, name, m ->
        val right = c.reveal && i == p.answer
        val wrong = c.reveal && i == picked && i != p.answer
        val accent = when { right -> BrandColors.Green; wrong -> BrandColors.Red; !c.reveal && i == picked -> BrandColors.Blue; else -> null }
        Box(m) {
            Tile(i, c.still || c.reveal, !c.reveal && picked == null, { mine = i; c.buzz.tap(); c.cmd(PlayCmd(PlayAction.PICK, pick = i)) },
                accent ?: MaterialTheme.colorScheme.outlineVariant, accent?.copy(alpha = 0.15f) ?: MaterialTheme.colorScheme.surfaceContainerLowest,
                Modifier.heightIn(min = 60.dp).alpha(if (c.reveal && accent == null) 0.5f else 1f)) {
                Column(Modifier.padding(horizontal = 8.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center) {
                    Text(name, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                    if (c.reveal) Chips(p.picks.filterValues { it == i }.keys.toList(), c, Modifier.padding(top = 4.dp))
                }
            }
        }
    }
    val gained = p.gained[c.me]
    when {
        c.reveal && gained != null -> Status("Right! +$gained", BrandColors.Green, celebrate = true, c = c)
        c.reveal && picked != null -> Status("Nope. It's ${p.result}.", BrandColors.Red)
        c.reveal -> Status("It's ${p.result}.")
        else -> Status(if (picked != null) "Locked in. ${p.acted.size} of ${c.people} in." else "${p.acted.size} of ${c.people} in.")
    }
    Announcer(p.quip, if (c.reveal) Pose.POINT else Pose.THINK)
}

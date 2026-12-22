// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.ui

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * The earth from space, for Pinpointless's globe: NASA's Blue Marble (made by tools/geo/build_geo.py), stretched over a
 * sphere of triangles, as the browser's globe.js does with WebGL. The sphere is eight patches of 90 by 90 degrees. Each
 * uses its part of web/earth/earth.webp (4096 by 2048), or once you're close, its own sharper web/earth/<n>.webp, read
 * only when it's looked at (the lite app has none, and stays with the first).
 */
internal object Earth {
    /** Pixels per degree in the whole-earth picture. */
    const val BASE_PER_DEGREE = 4096f / 360

    private const val N = 40 // squares along a patch's side
    private const val SIDE = N + 1
    private const val KEEP = 4 // sharp patches in memory (16 MB each)

    private class Pic(val bitmap: Bitmap) {
        val paint = Paint().apply {
            isFilterBitmap = true
            shader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        }
    }

    private var base by mutableStateOf<Pic?>(null)
    private val sharp = mutableStateMapOf<Int, Pic>()

    val ready get() = base != null

    private fun read(context: Context, name: String, shrink: Int = 1): Pic? = runCatching {
        context.assets.open("web/earth/$name.webp").use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = shrink }) }
    }.getOrNull()?.let(::Pic)

    private fun smallPhone(context: Context) = context.getSystemService(ActivityManager::class.java)?.isLowRamDevice == true

    /** Reads the whole-earth picture (at half size on a phone with little memory). */
    fun loadNow(context: Context) { if (base == null) base = read(context, "earth", if (smallPhone(context)) 2 else 1) }

    suspend fun load(context: Context) {
        if (base != null) return
        val pic = withContext(Dispatchers.IO) { read(context, "earth", if (smallPhone(context)) 2 else 1) }
        if (base == null) base = pic
    }

    /** Reads the sharp patches in [wanted], letting go of ones out of sight to make room. */
    suspend fun sharpen(context: Context, wanted: Set<Int>) {
        if (smallPhone(context)) return
        for (n in wanted) {
            if (n in sharp) continue
            if (sharp.size >= KEEP) sharp.remove(sharp.keys.firstOrNull { it !in wanted } ?: return)
            sharp[n] = withContext(Dispatchers.IO) { read(context, "$n") } ?: return
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var forgetting: Job? = null

    /** The globe's on screen: keep the pictures. */
    fun shown() { forgetting?.cancel() }

    /** The globe's gone: the sharp pictures go now, and the whole earth after a minute (it may only be a look at the chat). */
    fun hidden() {
        sharp.clear()
        forgetting?.cancel()
        forgetting = scope.launch { delay(60_000); base = null }
    }

    // ---------------------------------------------------------------- drawing

    /** Each patch's points on the unit sphere. */
    private val points = List(8) { n ->
        FloatArray(SIDE * SIDE * 3).also { out ->
            var o = 0
            for (j in 0..N) for (i in 0..N) {
                val lon = (n % 4 * 90 - 180 + 90.0 * i / N) * PI / 180
                val lat = (90 - n / 4 * 90 - 90.0 * j / N) * PI / 180
                out[o++] = (cos(lat) * cos(lon)).toFloat(); out[o++] = (cos(lat) * sin(lon)).toFloat(); out[o++] = sin(lat).toFloat()
            }
        }
    }
    private val at = FloatArray(SIDE * SIDE * 2)
    private val front = BooleanArray(SIDE * SIDE)
    private val tex = FloatArray(SIDE * SIDE * 2)
    private val index = ShortArray(N * N * 6)

    /**
     * The globe, [r] in radius about ([cx], [cy]) on a canvas [w] by [h], turned by the sines and cosines of the middle's
     * latitude ([sl], [cl]) and longitude ([so], [co]). Clip it to the circle: points round the back are pushed out to
     * the rim, as the drawn land's are. Only called from drawing, on the main thread.
     */
    fun draw(canvas: Canvas, w: Float, h: Float, cx: Float, cy: Float, r: Float, sl: Float, cl: Float, so: Float, co: Float) {
        val whole = base ?: return
        for (n in 0 until 8) {
            val p = points[n]
            for (k in 0 until SIDE * SIDE) {
                val px = p[k * 3]; val py = p[k * 3 + 1]; val pz = p[k * 3 + 2]
                val u = co * px + so * py
                var x = -so * px + co * py; var y = cl * pz - sl * u
                front[k] = sl * pz + cl * u > 0
                if (!front[k]) { val l = hypot(x, y).takeIf { it > 0 } ?: 1f; x /= l; y /= l }
                at[k * 2] = cx + x * r; at[k * 2 + 1] = cy - y * r
            }
            // The triangles facing us and on the canvas.
            var count = 0
            fun triangle(a: Int, b: Int, c: Int) {
                if (!front[a] && !front[b] && !front[c]) return
                val xa = at[a * 2]; val xb = at[b * 2]; val xc = at[c * 2]
                if (max(xa, max(xb, xc)) < 0 || min(xa, min(xb, xc)) > w) return
                val ya = at[a * 2 + 1]; val yb = at[b * 2 + 1]; val yc = at[c * 2 + 1]
                if (max(ya, max(yb, yc)) < 0 || min(ya, min(yb, yc)) > h) return
                index[count++] = a.toShort(); index[count++] = b.toShort(); index[count++] = c.toShort()
            }
            for (j in 0 until N) for (i in 0 until N) {
                val a = j * SIDE + i; val b = a + SIDE
                triangle(a, b, a + 1); triangle(a + 1, b, b + 1)
            }
            if (count == 0) continue
            val own = sharp[n]
            val pic = own ?: whole
            // Where this patch is in its picture, in pixels.
            val tw = if (own != null) own.bitmap.width.toFloat() else whole.bitmap.width / 4f
            val th = if (own != null) own.bitmap.height.toFloat() else whole.bitmap.height / 2f
            val tx = if (own != null) 0f else n % 4 * tw
            val ty = if (own != null) 0f else n / 4 * th
            var o = 0
            for (j in 0..N) for (i in 0..N) { tex[o++] = tx + tw * i / N; tex[o++] = ty + th * j / N }
            canvas.drawVertices(Canvas.VertexMode.TRIANGLES, at.size, at, 0, tex, 0, null, 0, index, 0, count, pic.paint)
        }
    }
}

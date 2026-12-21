// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Cover art: decoded small, remembered in memory and (for art from the web) on disk. */
internal object ArtCache {
    private val mem = android.util.LruCache<String, Bitmap>(200)

    fun decode(bytes: ByteArray, px: Int = 320): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
        var s = 1
        while (o.outWidth / (s * 2) >= px && o.outHeight / (s * 2) >= px) s *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = s })
    }

    fun memory(key: String): Bitmap? = mem.get(key)
    fun remember(key: String, b: Bitmap) { mem.put(key, b) }

    /** A podcast's art from the web: from disk if we have it, else fetched (only when online features allow). */
    suspend fun web(context: android.content.Context, url: String): Bitmap? = withContext(Dispatchers.IO) {
        mem.get(url)?.let { return@withContext it }
        val f = File(context.cacheDir, "art/" + Integer.toHexString(url.hashCode()) + ".img")
        // The copy on disk, else (none, or it couldn't be read) fetched. Without the brackets the fetch only ran when
        // there was no file at all.
        val bytes = (if (f.exists()) runCatching { f.readBytes() }.getOrNull() else null)
            ?: if (io.github.amruthwo.slackr.share.Net.blocked(context) != null) null else runCatching {
                val c = java.net.URL(url).openConnection() as java.net.HttpURLConnection
                c.connectTimeout = 10_000; c.readTimeout = 15_000
                c.inputStream.use { it.readBytes() }.also { if (it.size < 4_000_000) { f.parentFile?.mkdirs(); f.writeBytes(it) } }
            }.getOrNull()
        bytes?.let { decode(it) }?.also { mem.put(url, it) }
    }
}

/** Art in a rounded square, or a colored tile with an icon while there's none. */
@Composable
internal fun ArtTile(bitmap: Bitmap?, shape: Shape, modifier: Modifier, placeholder: ImageVector, tint: Color) {
    Box(modifier.clip(shape).background(tint.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
        if (bitmap != null) Image(bitmap.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        else Icon(placeholder, null, tint = tint, modifier = Modifier.size(24.dp))
    }
}

@Composable
internal fun WebArt(url: String, shape: Shape, modifier: Modifier, placeholder: ImageVector = Glyphs.Mic, tint: Color = BrandColors.Red) {
    val context = LocalContext.current
    val bmp by produceState(ArtCache.memory(url), url) { if (value == null && url.isNotEmpty()) value = ArtCache.web(context, url) }
    ArtTile(bmp, shape, modifier, placeholder, tint)
}

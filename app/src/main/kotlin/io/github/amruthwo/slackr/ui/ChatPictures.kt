// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.widget.ImageView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.amruthwo.slackr.core.ChatImage
import io.github.amruthwo.slackr.core.ImageStore
import io.github.amruthwo.slackr.core.net.MAX_UPLOAD
import io.github.amruthwo.slackr.core.party.Party
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer

/** A picture ready to upload, with its size for the layout. */
internal class Prepared(val bytes: ByteArray, val width: Int, val height: Int)

/**
 * Reads a picture someone picked (or a GIF from the keyboard). GIFs are sent as they are, so they keep moving;
 * other pictures are sent as they are when small, else shrunk to 1600 px as JPEG (which also turns HEIC photos
 * into something every browser can show). Null if it can't be read or is too big.
 */
internal suspend fun preparePicture(context: Context, uri: Uri): Prepared? = withContext(Dispatchers.IO) {
    runCatching {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return@runCatching null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val type = ImageStore.sniff(bytes)
        val w = bounds.outWidth; val h = bounds.outHeight
        when {
            type == "image/gif" -> if (bytes.size <= MAX_UPLOAD) Prepared(bytes, w, h) else null
            type != null && maxOf(w, h) <= 1600 && bytes.size <= 1_500_000 && w > 0 -> Prepared(bytes, w, h)
            else -> {
                // Decode (ImageDecoder turns the photo upright and reads HEIC), shrink, and save as JPEG.
                val bmp = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { d, info, _ ->
                    val s = info.size
                    val scale = minOf(1f, 1600f / maxOf(s.width, s.height))
                    d.setTargetSize(maxOf(1, (s.width * scale).toInt()), maxOf(1, (s.height * scale).toInt()))
                    d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }
                val out = ByteArrayOutputStream()
                bmp.compress(Bitmap.CompressFormat.JPEG, 85, out)
                Prepared(out.toByteArray(), bmp.width, bmp.height)
            }
        }
    }.getOrNull()
}

private val pictureBytes = object : android.util.LruCache<String, ByteArray>(24 shl 20) {
    override fun sizeOf(key: String, value: ByteArray) = value.size
}

private suspend fun loadPicture(party: Party, hash: String, maxPx: Int): Drawable? = withContext(Dispatchers.IO) {
    runCatching {
        val bytes = pictureBytes.get(hash) ?: run {
            val c = URL(party.imageUrl(hash)).openConnection() as HttpURLConnection
            c.connectTimeout = 5_000; c.readTimeout = 20_000
            c.inputStream.use { it.readBytes() }.also { pictureBytes.put(hash, it) }
        }
        ImageDecoder.decodeDrawable(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { d, info, _ ->
            val s = info.size
            val scale = minOf(1f, maxPx.toFloat() / maxOf(s.width, s.height))
            if (scale < 1f) d.setTargetSize(maxOf(1, (s.width * scale).toInt()), maxOf(1, (s.height * scale).toInt()))
        }
    }.getOrNull()
}

@Composable
private fun PictureView(party: Party, image: ChatImage, maxPx: Int, scale: ImageView.ScaleType, modifier: Modifier) {
    val drawable by produceState<Drawable?>(null, image.hash, maxPx) { value = loadPicture(party, image.hash, maxPx) }
    Box(modifier, contentAlignment = Alignment.Center) {
        val d = drawable
        if (d == null) Text("Loading…", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        else AndroidView(
            factory = { ImageView(it).apply { scaleType = scale } },
            update = { v -> if (v.drawable !== d) { v.setImageDrawable(d); (d as? AnimatedImageDrawable)?.start() } },
            modifier = Modifier.fillMaxSize(),
        )
    }
}

/** A picture in a message: up to 240 dp wide, tap for full screen. */
@Composable
internal fun ChatPicture(party: Party, image: ChatImage, modifier: Modifier = Modifier) {
    var full by remember { mutableStateOf(false) }
    val aspect = if (image.width > 0 && image.height > 0) (image.width.toFloat() / image.height).coerceIn(0.5f, 2.5f) else 4f / 3f
    PictureView(party, image, 720, ImageView.ScaleType.CENTER_CROP,
        modifier.widthIn(max = 240.dp).fillMaxWidth().aspectRatio(aspect).clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant).clickable { full = true })
    if (full) {
        Dialog(onDismissRequest = { full = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Box(Modifier.fillMaxSize().background(Color.Black).clickable { full = false }.padding(8.dp)) {
                PictureView(party, image, 2048, ImageView.ScaleType.FIT_CENTER, Modifier.fillMaxSize())
            }
        }
    }
}

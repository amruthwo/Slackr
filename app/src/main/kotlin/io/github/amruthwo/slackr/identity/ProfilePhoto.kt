// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.identity

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import io.github.amruthwo.slackr.core.sha256
import io.github.amruthwo.slackr.core.toHex
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File

/** The optional profile photo: cropped square, 128 px, JPEG, addressed by its SHA-256 (SPEC §11). */
object ProfilePhoto {
    const val SIZE = 128

    fun file(context: Context) = File(context.filesDir, "profile/photo.jpg")

    /** Decodes a picked image, crops the middle square and scales it to 128 px. */
    suspend fun prepare(context: Context, uri: Uri): ByteArray = withContext(Dispatchers.IO) {
        val src = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { d, info, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            // Decode no bigger than needed: the short side down to about 4x the final size.
            val short = minOf(info.size.width, info.size.height)
            val scale = (short / (SIZE * 4)).coerceAtLeast(1)
            d.setTargetSize(info.size.width / scale, info.size.height / scale)
        }
        val side = minOf(src.width, src.height)
        val square = Bitmap.createBitmap(src, (src.width - side) / 2, (src.height - side) / 2, side, side)
        val small = Bitmap.createScaledBitmap(square, SIZE, SIZE, true)
        ByteArrayOutputStream().also { small.compress(Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray()
    }

    /** Saves the photo and returns its hash. */
    fun save(context: Context, jpeg: ByteArray): String {
        val f = file(context)
        f.parentFile?.mkdirs()
        f.writeBytes(jpeg)
        return sha256(jpeg).toHex()
    }

    fun delete(context: Context) {
        file(context).delete()
    }

    fun decode(bytes: ByteArray): Bitmap? = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)

    fun load(context: Context): Bitmap? = file(context).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) }
}

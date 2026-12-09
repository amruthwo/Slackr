// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.amruthwo.slackr.core.ProfileColor

/** A round avatar: the photo if there is one, else the emoji on the profile color. */
@Composable
fun Avatar(emoji: String, color: ProfileColor, photo: Bitmap?, size: Dp, modifier: Modifier = Modifier) {
    val dark = LocalSemantic.current.dark
    Box(
        modifier.size(size).clip(CircleShape).background(color.avatarColor(dark)),
        contentAlignment = Alignment.Center,
    ) {
        if (photo != null) {
            val img = remember(photo) { photo.asImageBitmap() }
            Image(img, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(size))
        } else {
            val fontSize = with(LocalDensity.current) { (size * 0.55f).toSp() }
            Text(emoji, fontSize = fontSize)
        }
    }
}

val AvatarSmall = 32.dp

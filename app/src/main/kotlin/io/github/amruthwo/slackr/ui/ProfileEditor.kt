// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.ui

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyHorizontalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.amruthwo.slackr.Me
import io.github.amruthwo.slackr.core.NodeId
import io.github.amruthwo.slackr.core.Names
import io.github.amruthwo.slackr.core.Profile
import io.github.amruthwo.slackr.core.ProfileColor
import io.github.amruthwo.slackr.identity.ProfilePhoto
import kotlinx.coroutines.launch

/** This device's saved photo, reloaded when its hash changes. */
@Composable
fun rememberMyPhoto(photoHash: String?): Bitmap? {
    val context = LocalContext.current
    return remember(photoHash) { photoHash?.let { ProfilePhoto.load(context) } }
}

/**
 * Name with 🎲 reroll, emoji, color and an optional photo (SPEC §11). Used as the first-run sheet and
 * from the avatar in the top bar.
 */
@Composable
fun ProfileEditor(
    profile: Profile,
    saveLabel: String,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(profile.name) }
    var emoji by remember { mutableStateOf(profile.emoji) }
    var color by remember { mutableStateOf(profile.color) }
    val savedPhoto = rememberMyPhoto(profile.photoHash)
    // null = unchanged; empty = removed; else a new JPEG.
    var newPhoto by remember { mutableStateOf<ByteArray?>(null) }
    var photoError by remember { mutableStateOf<String?>(null) }
    val newBitmap = remember(newPhoto) { newPhoto?.takeIf { it.isNotEmpty() }?.let(ProfilePhoto::decode) }
    val shownPhoto = if (newPhoto == null) savedPhoto else newBitmap
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            photoError = null
            runCatching { ProfilePhoto.prepare(context, uri) }
                .onSuccess { newPhoto = it }
                .onFailure { photoError = "Couldn't open that picture." }
        }
    }
    fun pickPhoto() = picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))

    Column(modifier, verticalArrangement = Arrangement.spacedBy(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Avatar(emoji, color, shownPhoto, 96.dp, Modifier.clickable(onClickLabel = "Choose a photo") { pickPhoto() })
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = ::pickPhoto) { Text(if (shownPhoto == null) "Add a photo" else "Change photo") }
            if (shownPhoto != null) TextButton(onClick = { newPhoto = ByteArray(0) }) { Text("Remove photo") }
        }
        photoError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }

        OutlinedTextField(
            value = name,
            onValueChange = { name = it.take(Profile.MAX_NAME) },
            label = { Text("Your name") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            supportingText = { Text("Everyone in your watch party sees this.") },
            trailingIcon = {
                IconButton(onClick = {
                    val n = Names.random()
                    name = n.name
                    emoji = n.emoji
                }) { Text("🎲", fontSize = 22.sp, modifier = Modifier.semantics { contentDescription = "Roll a random name" }) }
            },
        )

        Section("Emoji") {
            LazyHorizontalGrid(
                rows = GridCells.Fixed(3),
                modifier = Modifier.fillMaxWidth().height(44.dp * 3 + 4.dp * 2),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                items(Names.emojiChoices) { e ->
                    val selected = e == emoji
                    Box(
                        Modifier.size(44.dp).clip(RoundedCornerShape(12.dp))
                            .then(if (selected) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(12.dp)) else Modifier)
                            .clickable { emoji = e }
                            .semantics { contentDescription = "Emoji $e" + if (selected) ", selected" else "" },
                        contentAlignment = Alignment.Center,
                    ) { Text(e, fontSize = 24.sp) }
                }
            }
        }

        Section("Color") {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                for (c in ProfileColor.entries) {
                    val selected = c == color
                    Box(
                        Modifier.size(44.dp).clip(CircleShape)
                            .border(BorderStroke(if (selected) 3.dp else 0.dp, MaterialTheme.colorScheme.onSurface), CircleShape)
                            .clickable { color = c }
                            .semantics { contentDescription = c.name.lowercase() + if (selected) ", selected" else "" },
                        contentAlignment = Alignment.Center,
                    ) {
                        Avatar("", c, null, 36.dp)
                        if (selected) Icon(Icons.Rounded.Check, null, tint = MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
        }

        Text(
            "Your key fingerprint: ${NodeId.fingerprint(profile.nodeId)}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )

        Button(
            onClick = {
                Me.save(context, name, emoji, color, newPhoto)
                onDone()
            },
            shapes = ButtonDefaults.shapes(),
            modifier = Modifier.fillMaxWidth().height(48.dp),
        ) { FitText(saveLabel) }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        content()
    }
}

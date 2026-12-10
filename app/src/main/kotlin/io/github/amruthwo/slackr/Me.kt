// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr

import android.content.Context
import io.github.amruthwo.slackr.core.Names
import io.github.amruthwo.slackr.core.Profile
import io.github.amruthwo.slackr.core.ProfileColor
import io.github.amruthwo.slackr.identity.Identity
import io.github.amruthwo.slackr.identity.ProfilePhoto
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** This device's own profile, built from the node identity and the saved settings. */
object Me {
    private val _profile = MutableStateFlow(Profile("", "", ""))
    val profile: StateFlow<Profile> = _profile

    fun init(context: Context) {
        val id = Identity.nodeId
        val fallback = Names.forNode(id)
        val hash = Prefs.photoHash?.takeIf { ProfilePhoto.file(context).exists() }
        _profile.value = Profile(
            nodeId = id,
            name = Prefs.profileName ?: fallback.name,
            emoji = Prefs.profileEmoji ?: fallback.emoji,
            color = Prefs.profileColor ?: ProfileColor.entries[(id.hashCode() and 0x7fffffff) % 4],
            photoHash = hash,
            dmKey = io.github.amruthwo.slackr.core.DmBox.encodeKey(Identity.dmKeys.public),
        )
    }

    /** Saves the profile. [photo]: null keeps the current photo, an empty array removes it. */
    fun save(context: Context, name: String, emoji: String, color: ProfileColor, photo: ByteArray?) {
        val hash = when {
            photo == null -> _profile.value.photoHash
            photo.isEmpty() -> { ProfilePhoto.delete(context); null }
            else -> ProfilePhoto.save(context, photo)
        }
        Prefs.profileName = Profile.cleanName(name).ifEmpty { Names.forNode(Identity.nodeId).name }
        Prefs.profileEmoji = emoji
        Prefs.profileColor = color
        Prefs.photoHash = hash
        Prefs.profileSetUp = true
        init(context)
    }
}

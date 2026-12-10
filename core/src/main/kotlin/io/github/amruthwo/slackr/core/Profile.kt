// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.core

import kotlinx.serialization.Serializable

/** Profile colors: the four brand colors plus two neutrals. */
@Serializable
enum class ProfileColor { BLUE, GREEN, RED, YELLOW, SLATE, SAND }

@Serializable
enum class Role { OWNER, MODERATOR, MEMBER }

/** What other people see of you. Flooded, signed, as a `profile` message from Phase 2. */
@Serializable
data class Profile(
    val nodeId: String,
    val name: String,
    val emoji: String,
    val color: ProfileColor = ProfileColor.BLUE,
    /** SHA-256 (hex) of a 128 px square photo, fetched once and cached by hash. */
    val photoHash: String? = null,
    val isWeb: Boolean = false,
    val role: Role = Role.MEMBER,
    /** Public X25519 key for private messages (base64), if this device can receive them. */
    val dmKey: String? = null,
) {
    companion object {
        const val MAX_NAME = 32

        /** Trims, collapses spaces, drops control characters and caps the length. */
        fun cleanName(raw: String): String =
            raw.filterNot { it.isISOControl() }.trim().replace(Regex("\\s+"), " ").take(MAX_NAME).trim()
    }
}

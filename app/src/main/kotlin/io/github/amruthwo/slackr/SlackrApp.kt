// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr

import android.app.Application
import io.github.amruthwo.slackr.identity.Identity

class SlackrApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Prefs.init(this)
        Identity.init(this)
        Me.init(this)
        io.github.amruthwo.slackr.party.LocalMedia.init(this)
        io.github.amruthwo.slackr.party.Library.init(this)
        io.github.amruthwo.slackr.party.Playlists.init(this)
        io.github.amruthwo.slackr.share.Podcasts.init(this)
        io.github.amruthwo.slackr.party.MusicTags.start(this) // songs added before tags were read
    }
}

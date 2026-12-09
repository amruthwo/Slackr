// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size

/**
 * The few icons the party screen needs that aren't in material-icons-core (Material Symbols, Apache-2.0).
 * The same paths as the web client's, so both look alike.
 */
object Glyphs {
    private fun icon(name: String, d: String) = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
        .addPath(addPathNodes(d), fill = SolidColor(Color.Black)).build()

    val Play = icon("play", "M8 5v14l11-7z")
    val Pause = icon("pause", "M6 19h4V5H6v14zm8-14v14h4V5h-4z")
    val Next = icon("next", "M6 18l8.5-6L6 6v12zM16 6v12h2V6h-2z")
    val Previous = icon("prev", "M6 6h2v12H6zm3.5 6l8.5 6V6z")
    val Up = icon("up", "M7.41 15.41L12 10.83l4.59 4.58L18 14l-6-6-6 6z")
    val Down = icon("down", "M7.41 8.59L12 13.17l4.59-4.58L18 10l-6 6-6-6 1.41-1.41z")
    val Remove = icon("remove", "M6 19c0 1.1.9 2 2 2h8c1.1 0 2-.9 2-2V7H6v12zM19 4h-3.5l-1-1h-5l-1 1H5v2h14V4z")
    val PlayNow = icon("playNow", "M10 16.5l6-4.5-6-4.5v9zM12 2C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zm0 18c-4.41 0-8-3.59-8-8s3.59-8 8-8 8 3.59 8 8-3.59 8-8 8z")
    val Qr = icon("qr", "M3 11h8V3H3v8zm2-6h4v4H5V5zM3 21h8v-8H3v8zm2-6h4v4H5v-4zM13 3v8h8V3h-8zm6 6h-4V5h4v4zM19 19h2v2h-2zM13 13h2v2h-2zM15 15h2v2h-2zM13 17h2v2h-2zM15 19h2v2h-2zM17 17h2v2h-2zM17 13h2v2h-2zM19 15h2v2h-2z")
    val Leave = icon("leave", "M10.09 15.59L11.5 17l5-5-5-5-1.41 1.41L12.67 11H3v2h9.67l-2.58 2.59zM19 3H5c-1.11 0-2 .9-2 2v4h2V5h14v14H5v-4H3v4c0 1.1.89 2 2 2h14c1.1 0 2-.9 2-2V5c0-1.1-.9-2-2-2z")
    val DragHandle = icon("drag", "M20 9H4v2h16V9zM4 15h16v-2H4v2z")
    val Folder = icon("folder", "M10 4H4c-1.1 0-1.99.9-1.99 2L2 18c0 1.1.9 2 2 2h16c1.1 0 2-.9 2-2V8c0-1.1-.9-2-2-2h-8l-2-2z")
}

/** The four-color logo at the left of the top bar (Home and the party screen). */
@androidx.compose.runtime.Composable
fun TopBarLogo() = androidx.compose.foundation.Image(
    androidx.compose.ui.res.painterResource(io.github.amruthwo.slackr.R.drawable.logo), contentDescription = null,
    modifier = androidx.compose.ui.Modifier.padding(start = 12.dp, end = 4.dp).size(32.dp),
)

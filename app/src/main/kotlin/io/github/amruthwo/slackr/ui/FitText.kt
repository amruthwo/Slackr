// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.ui

import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp

/**
 * One line of text that shrinks to fit its space (down to [minSize]) instead of being cut off.
 * Use it for every button label and title that has to fit a phone held upright.
 */
@Composable
fun FitText(
    text: String,
    modifier: Modifier = Modifier,
    maxSize: TextUnit = TextUnit.Unspecified,
    minSize: TextUnit = 10.sp,
    color: Color = LocalContentColor.current,
    fontWeight: FontWeight? = null,
    textAlign: TextAlign = TextAlign.Center,
    style: TextStyle = LocalTextStyle.current,
) {
    val max = if (maxSize == TextUnit.Unspecified) style.fontSize.takeIf { it != TextUnit.Unspecified } ?: 14.sp else maxSize
    Text(
        text, modifier, color = color, fontWeight = fontWeight, maxLines = 1, softWrap = false,
        textAlign = textAlign, style = style,
        autoSize = TextAutoSize.StepBased(minFontSize = minSize, maxFontSize = max),
    )
}

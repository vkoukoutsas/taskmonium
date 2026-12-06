package com.vkoukoutsas.taskmonium.core.ui

import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign

/**
 * UX-25 B: a one-line number with tabular figures that steps its font size down to fit its width (at most [style]'s
 * size, at least half of it), so "10h 05m" stays whole at 200 % font size.
 */
@Composable
internal fun FittingNumber(text: String, style: TextStyle, color: Color, modifier: Modifier = Modifier) {
    val maxSize = style.fontSize
    BasicText(
        text,
        modifier = modifier,
        style = style.copy(color = color, fontFeatureSettings = "tnum", textAlign = TextAlign.Center),
        maxLines = 1,
        softWrap = false,
        autoSize = TextAutoSize.StepBased(minFontSize = maxSize * MIN_NUMBER_SCALE, maxFontSize = maxSize),
    )
}

private const val MIN_NUMBER_SCALE = 0.5f

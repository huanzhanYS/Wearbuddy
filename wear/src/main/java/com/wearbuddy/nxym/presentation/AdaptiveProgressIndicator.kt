package com.wearbuddy.nxym.presentation

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.LocalReduceMotion
import androidx.wear.compose.material3.MaterialTheme

/** Static, accessible waiting indication when the user asks to reduce motion. */
@Composable
fun AdaptiveCircularProgressIndicator(modifier: Modifier = Modifier, strokeWidth: Dp? = null) {
    if (!LocalReduceMotion.current) {
        if (strokeWidth == null) androidx.wear.compose.material3.CircularProgressIndicator(modifier = modifier)
        else androidx.wear.compose.material3.CircularProgressIndicator(modifier = modifier, strokeWidth = strokeWidth)
        return
    }
    val color = MaterialTheme.colorScheme.primary
    Canvas(modifier.size(24.dp).semantics { progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate }) {
        val width = (strokeWidth ?: 3.dp).toPx()
        drawArc(color, -90f, 240f, false, Offset(width / 2, width / 2),
            Size((size.width - width).coerceAtLeast(0f), (size.height - width).coerceAtLeast(0f)),
            style = Stroke(width, cap = StrokeCap.Round))
    }
}

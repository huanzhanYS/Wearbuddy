package com.wearbuddy.nxym.presentation

import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.os.Build
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import kotlin.math.PI

internal val LocalRoundToast = staticCompositionLocalOf<(String) -> Unit> { {} }

/** Keep the screen interactive. Only record the backdrop while the glass is visible. */
@Composable
internal fun RoundToastHost(message: String?, blurEnabled: Boolean = true, content: @Composable () -> Unit) {
    var last by remember { mutableStateOf<String?>(null) }
    val progress by animateFloatAsState(
        targetValue = if (message == null) 0f else 1f,
        animationSpec = if (androidx.wear.compose.foundation.LocalReduceMotion.current) androidx.compose.animation.core.snap()
            else tween(if (message == null) 240 else 480),
        label = "Round toast",
        finishedListener = { if (it == 0f) last = null }
    )
    androidx.compose.runtime.LaunchedEffect(message) {
        if (message != null) last = message
    }
    val label = message ?: last
    val scene = rememberGraphicsLayer()
    val blur = rememberGraphicsLayer()
    val useBlur = blurEnabled && label != null && Build.VERSION.SDK_INT >= 31
    Box(Modifier.fillMaxSize()) {
        Box(if (!useBlur) Modifier.fillMaxSize() else Modifier.fillMaxSize().drawWithContent {
            scene.record { this@drawWithContent.drawContent() }
            drawLayer(scene)
        }) { content() }
        if (label == null) return@Box
        Box(Modifier.fillMaxSize().semantics {
            liveRegion = LiveRegionMode.Polite
            text = AnnotatedString(label)
        }.drawWithCache {
            val radius = size.minDimension / 2f
            val cx = size.width / 2f
            val cy = size.height - radius
            // 480px reference dial: 18px inset, 54px band and 27px type.
            val inset = radius * .075f
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.WHITE
                textSize = (radius * .1125f * fontScale).coerceAtLeast(11.dp.toPx()).coerceAtMost(radius * .145f)
                typeface = Typeface.create("sans-serif", Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }
            val lineHeight = paint.fontSpacing
            val band = maxOf(radius * .225f, lineHeight + 5.dp.toPx())
            val arcRadius = radius - inset - band / 2
            val maxSweep = 1.92f
            val maxWidth = (arcRadius - 2 * lineHeight) * maxSweep
            val lines = mutableListOf<String>()
            var rest = label.replace('\n', ' ').trim()
            while (rest.isNotEmpty() && lines.size < 3) {
                val count = paint.breakText(rest, true, maxWidth, null).coerceAtLeast(1)
                lines += if (lines.size == 2 && count < rest.length) rest.take(count - 1) + "…" else rest.take(count)
                rest = rest.drop(count).trimStart()
            }
            if (lines.isEmpty()) return@drawWithCache onDrawBehind {}
            val thickness = band + lineHeight * (lines.size - 1)
            val middle = arcRadius - (lines.size - 1) * lineHeight / 2
            val radii = lines.indices.map { i -> arcRadius - (lines.lastIndex - i) * lineHeight }
            val sweep = lines.indices.maxOf { paint.measureText(lines[it]) / radii[it] } + .27f
            fun arc(r: Float) = Path().apply {
                val degrees = (sweep * 180 / PI).toFloat()
                addArc(cx - r, cy - r, cx + r, cy + r, 90 + degrees / 2, -degrees)
            }
            val glass = Path().also {
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeCap = Paint.Cap.ROUND
                    strokeWidth = thickness
                }.getFillPath(arc(middle), it)
            }.asComposePath()
            val baselines = radii.map(::arc)
            // Keep the scrolling page visible through the glass. Blur only fine edges.
            if (useBlur) blur.renderEffect = BlurEffect(.7.dp.toPx(), .7.dp.toPx(), TileMode.Clamp)
            val travel = size.height - glass.getBounds().top + 2.dp.toPx()
            onDrawBehind {
                val offset = (1 - progress) * travel
                if (useBlur) {
                    blur.record { drawLayer(scene) }
                    translate(top = offset) {
                        clipPath(glass) { translate(top = -offset) { drawLayer(blur) } }
                    }
                }
                translate(top = offset) {
                    drawPath(glass, Color(0xFF272727), alpha = .9f - .1f * progress)
                    drawPath(glass, Color.White.copy(alpha = .115f), style = Stroke(.95.dp.toPx()))
                    drawIntoCanvas { canvas ->
                        lines.forEachIndexed { i, line ->
                            canvas.nativeCanvas.drawTextOnPath(
                                line, baselines[i], 0f, -(paint.ascent() + paint.descent()) / 2, paint
                            )
                        }
                    }
                }
            }
        })
    }
}

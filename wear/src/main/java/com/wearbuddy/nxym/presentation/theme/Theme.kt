package com.wearbuddy.nxym.presentation.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.wear.compose.material3.ColorScheme
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.MotionScheme
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.snap
import androidx.wear.compose.foundation.LocalReduceMotion
import com.wearbuddy.nxym.data.CloudSettings

/**
 * Wearbuddy 主题：Material 3 Expressive，默认 M3e 蓝，提供 10 款腕上深色主题。
 *
 * 字体大小设置通过缩放 Density.fontScale 实现（系统原生语义，作用于所有 sp 文本）。
 */

private fun AccentPalette.toColorScheme(): ColorScheme = ColorScheme(
    primary = primary,
    primaryDim = primaryDim,
    onPrimary = onPrimary,
    primaryContainer = primaryContainer,
    onPrimaryContainer = onPrimaryContainer,
    secondary = secondary,
    secondaryDim = secondaryDim,
    secondaryContainer = secondaryContainer,
    onSecondary = onSecondary,
    onSecondaryContainer = onSecondaryContainer,
    tertiary = tertiary,
    tertiaryDim = tertiaryDim,
    tertiaryContainer = tertiaryContainer,
    onTertiary = onTertiary,
    onTertiaryContainer = onTertiaryContainer,
    surfaceContainerLow = ColorSurfaceLow,
    surfaceContainer = ColorSurface,
    surfaceContainerHigh = ColorSurfaceHigh,
    onSurface = ColorOnSurface,
    onSurfaceVariant = ColorOnSurfaceVariant,
    outline = ColorOutline,
    outlineVariant = ColorOutlineVariant,
    background = ColorBackground,
    onBackground = ColorOnBackground,
    error = ColorError,
    errorDim = ColorErrorDim,
    errorContainer = ColorErrorContainer,
    onError = ColorOnError,
    onErrorContainer = ColorOnErrorContainer
)

private val ColorSchemes: Map<String, ColorScheme> =
    AccentPalettes.mapValues { (_, palette) -> palette.toColorScheme() }

val AllThemeIds: List<String> = AccentPalettes.keys.toList()

fun colorSchemeOf(themeColor: String): ColorScheme =
    ColorSchemes[themeColor] ?: ColorSchemes.getValue(CloudSettings.THEME_BLUE)

fun fontScaleOf(fontScale: String): Float = when (fontScale) {
    CloudSettings.FONT_SMALL -> 0.85f
    CloudSettings.FONT_LARGE -> 1.2f
    else -> 1.0f
}

@Composable
fun WearbuddyTheme(
    themeColor: String = CloudSettings.THEME_BLUE,
    fontScale: String = CloudSettings.FONT_STANDARD,
    reduceMotion: Boolean = LocalReduceMotion.current,
    content: @Composable () -> Unit
) {
    val density = LocalDensity.current
    val scale = fontScaleOf(fontScale)
    CompositionLocalProvider(
        LocalDensity provides Density(density.density, density.fontScale * scale),
        LocalReduceMotion provides reduceMotion
    ) {
        MaterialTheme(
            colorScheme = colorSchemeOf(themeColor),
            motionScheme = if (reduceMotion) ReducedMotionScheme else MotionScheme.expressive(),
            content = content
        )
    }
}

private object ReducedMotionScheme : MotionScheme {
    override fun <T> defaultSpatialSpec(): FiniteAnimationSpec<T> = snap()
    override fun <T> fastSpatialSpec(): FiniteAnimationSpec<T> = snap()
    override fun <T> slowSpatialSpec(): FiniteAnimationSpec<T> = snap()
    override fun <T> defaultEffectsSpec(): FiniteAnimationSpec<T> = snap()
    override fun <T> fastEffectsSpec(): FiniteAnimationSpec<T> = snap()
    override fun <T> slowEffectsSpec(): FiniteAnimationSpec<T> = snap()
}

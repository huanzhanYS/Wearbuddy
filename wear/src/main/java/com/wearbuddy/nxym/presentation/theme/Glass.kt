package com.wearbuddy.nxym.presentation.theme

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.wear.compose.material3.ColorScheme
import androidx.wear.compose.material3.MaterialTheme

/**
 * 全局液态玻璃开关。放在主题里而不是逐组件传参：
 * 卡片、按钮、弹窗的容器色都来自 [ColorScheme]，改一次全站生效。
 */
val LocalGlassEnabled = staticCompositionLocalOf { false }

/** 磨砂色：往白色提一点亮度再降不透明度，玻璃才会显得「比底亮」，而不是一块暗补丁。 */
private fun frost(color: Color, alpha: Float, lift: Float): Color =
    lerp(color, Color.White, lift).copy(alpha = alpha)

/**
 * 玻璃模式下把「容器色」改成半透明，让底下的流动背景透上来。
 *
 * - `surfaceContainer`：卡片（Card）与填充式按钮（SettingRow / FilledTonalButton）的容器色；
 * - `surfaceContainerHigh`：弹窗、开关等更靠前的一层，透明度留高一些保证文字可读；
 * - `background`：设为全透明，页面自己的 `ScreenScaffold` 才不会用纯黑把背景盖住。
 *
 * 只调亮度与不透明度、不改色相，所以四种主题色的观感是一致的。
 */
fun glassColorScheme(base: ColorScheme): ColorScheme = base.copy(
    surfaceContainerLow = frost(base.surfaceContainerLow, alpha = 0.24f, lift = 0.05f),
    surfaceContainer = frost(base.surfaceContainer, alpha = 0.48f, lift = 0.10f),
    surfaceContainerHigh = frost(base.surfaceContainerHigh, alpha = 0.66f, lift = 0.12f),
    background = Color.Transparent
)

/**
 * 液态玻璃的底：一层近黑的底色 + 三团主题色光斑 + 一道斜向高光。
 *
 * 光斑用径向渐变画，本身就是「糊」的，所以不需要真的做背景模糊（RenderEffect 要 31+，
 * 而且整屏模糊在手表上很费电）。光斑每 24 秒缓慢来回漂一次，只在绘制阶段读动画值，
 * 不触发重组。
 *
 * 光斑刻意避开左上角：那里是系统时钟（TimeText），底色必须压住才看得清。
 */
@Composable
fun LiquidBackdrop(modifier: Modifier = Modifier, animated: Boolean = true) {
    val scheme = MaterialTheme.colorScheme
    // 用 Dim 这一档：比 primary 更饱和，透过滤镜才有颜色；
    // 第三团沿用主色而不是第三色——琥珀主题的第三色偏绿，和暖色叠在一起会发浑。
    val glow = scheme.primaryDim
    val glowCool = scheme.secondaryDim
    val glowSoft = scheme.primary

    val drift = if (animated) {
        val transition = rememberInfiniteTransition(label = "glass")
        val value by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 24_000, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "drift"
        )
        value
    } else {
        0f
    }

    Canvas(modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        drawRect(Color(0xFF06070B))

        fun blob(centerX: Float, centerY: Float, radius: Float, tint: Color, alpha: Float) {
            val center = Offset(centerX, centerY)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        tint.copy(alpha = alpha),
                        tint.copy(alpha = alpha * 0.35f),
                        Color.Transparent
                    ),
                    center = center,
                    radius = radius
                ),
                radius = radius,
                center = center
            )
        }

        // 左中：主色，最亮的一团，列表主体透上来的颜色主要来自这里
        blob(w * (0.18f + 0.06f * drift), h * 0.58f, w * 0.92f, glow, 0.62f)
        // 右上：冷一点的那一档，横向漂移最明显，让玻璃「流动」起来
        blob(w * (1.02f - 0.10f * drift), h * 0.16f, w * 0.62f, glowCool, 0.34f)
        // 底部：主色的柔光，托一下列表下半部分的层次
        blob(w * (0.52f + 0.05f * drift), h * (1.06f - 0.05f * drift), w * 0.88f, glowSoft, 0.26f)

        // 顶部压暗：保住左上角时钟与标题的可读性
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(Color.Black.copy(alpha = 0.55f), Color.Transparent),
                startY = 0f,
                endY = h * 0.30f
            )
        )
        // 底部压暗：保住列表最后几行
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.45f)),
                startY = h * 0.55f,
                endY = h
            )
        )
        // 斜向高光：左上到右下的一层薄白，给玻璃一点「反光」
        drawRect(
            brush = Brush.linearGradient(
                colors = listOf(Color.White.copy(alpha = 0.06f), Color.Transparent),
                start = Offset(w * 0.1f, 0f),
                end = Offset(w * 0.95f, h * 0.75f)
            )
        )
    }
}

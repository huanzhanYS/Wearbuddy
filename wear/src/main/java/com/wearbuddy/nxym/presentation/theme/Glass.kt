package com.wearbuddy.nxym.presentation.theme

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.ColorScheme
import androidx.wear.compose.material3.MaterialTheme
import kotlinx.coroutines.delay

/**
 * 全局液态玻璃开关。放在主题里而不是逐组件传参：
 * 卡片、按钮、弹窗的容器色都来自 [ColorScheme]，改一次全站生效。
 */
val LocalGlassEnabled = staticCompositionLocalOf { false }

/**
 * 背景模糊半径：约屏幕宽度的 1/10。
 *
 * 再小色块边界会露出来抢字，再大就糊成一整块、看不出"流动"。手表 GPU 弱，
 * 全屏高斯模糊是这里最贵的一笔，所以半径压在 24 dp，并用下面的低版本外晕兜底。
 */
private val BLUR_RADIUS = 24.dp

/**
 * 光斑漂移拆成 48 步、每步 500 ms：24 秒一个往返和原来一样慢，
 * 但重绘从每帧 60 次降到每秒 2 次——模糊之后位移本来就看不太出来，
 * 没必要为了肉眼不可见的中间帧一直重算 RenderEffect。
 */
private const val DRIFT_STEPS = 48
private const val DRIFT_STEP_MS = 500L

/** 颗粒的不透明度（0-255）。再高会显脏，再低就看不见磨砂质感。 */
private const val NOISE_ALPHA = 10

/** 磨砂色：往白色提一点亮度再降不透明度，玻璃才会显得「比底亮」，而不是一块暗补丁。 */
private fun frost(color: Color, alpha: Float, lift: Float): Color =
    lerp(color, Color.White, lift).copy(alpha = alpha)

/**
 * 颗粒噪声。
 *
 * 背景是纯渐变，高斯模糊之后**肉眼看不出差别**——模糊本来是为了抹掉背景里的细节，
 * 而渐变没有细节可抹。真正让「磨砂」成立的是这层颗粒：它像一个固定的散射面，
 * 卡片叠上去时能感到中间隔了一层玻璃，而不是直接压在渐变上。
 *
 * 160×160 平铺、只建一次；alpha 压得很低，只提供质感，不参与明暗。
 */
@Composable
private fun rememberNoise(): ImageBitmap = remember {
    val size = 160
    val pixels = IntArray(size * size)
    val random = java.util.Random(0x5EED)
    for (index in pixels.indices) {
        val value = random.nextInt(256)
        pixels[index] = android.graphics.Color.argb(NOISE_ALPHA, value, value, value)
    }
    android.graphics.Bitmap
        .createBitmap(pixels, size, size, android.graphics.Bitmap.Config.ARGB_8888)
        .asImageBitmap()
}

/**
 * 玻璃模式下把「容器色」改成半透明，让底下的模糊背景透上来。
 *
 * - `surfaceContainer`：卡片（Card）与填充式按钮（SettingRow / FilledTonalButton）的容器色；
 * - `surfaceContainerHigh`：弹窗、开关等更靠前的一层；
 * - `background`：设为全透明，页面自己的 `ScreenScaffold` 才不会用纯黑把背景盖住。
 *
 * 不透明度定得比早期版本高（0.48 → 0.64）：背景现在是真的模糊，
 * 但模糊只解决「色块硬边抢字」，不解决「对比度不够」，
 * 卡片本身还得有足够的遮盖力，文字才站得住。
 */
fun glassColorScheme(base: ColorScheme): ColorScheme = base.copy(
    surfaceContainerLow = frost(base.surfaceContainerLow, alpha = 0.30f, lift = 0.06f),
    surfaceContainer = frost(base.surfaceContainer, alpha = 0.64f, lift = 0.10f),
    surfaceContainerHigh = frost(base.surfaceContainerHigh, alpha = 0.80f, lift = 0.12f),
    background = Color.Transparent
)

/**
 * 液态玻璃的底：一层近黑的底色 + 三团主题色光斑 + 一道斜向高光，**整层做高斯模糊**。
 *
 * 为什么模糊放在背景而不是卡片：Compose 没有"采样卡片背后再模糊"的原生能力
 * （要 31+ 的 RenderEffect 手动捕获，或引入第三方库）。好在背景完全由这里绘制，
 * 把背景自己糊开，再让半透明卡片叠上去，视觉上就是毛玻璃——
 * 而且省掉一次整屏捕获，手表上跑得动。
 *
 * 分层是刻意的：光斑层模糊，压暗层不模糊。渐变本身够柔，糊了只会把四角提亮，
 * 正好和「保住时钟、标题、末行文字」的目的相反。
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
    val noise = rememberNoise()
    val noiseBrush = remember(noise) {
        ShaderBrush(ImageShader(noise, TileMode.Repeated, TileMode.Repeated))
    }

    // 手动步进而不是 infiniteTransition：模糊之后每帧重算 RenderEffect 太浪费，
    // 三角波慢速推进，视觉上仍是「缓慢流动」。
    var drift by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(animated) {
        if (!animated) {
            drift = 0f
            return@LaunchedEffect
        }
        var step = 0
        while (true) {
            val phase = (step % DRIFT_STEPS).toFloat() / DRIFT_STEPS
            drift = if (phase <= 0.5f) phase * 2f else (1f - phase) * 2f
            step++
            delay(DRIFT_STEP_MS)
        }
    }

    Box(modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().blur(BLUR_RADIUS)) {
            Canvas(Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                drawRect(Color(0xFF06070B))

                fun blob(centerX: Float, centerY: Float, radius: Float, tint: Color, alpha: Float) {
                    val center = Offset(centerX, centerY)
                    // 外晕：更大更淡的一圈。API 31 以下 blur 是 no-op，
                    // 靠这一圈先把色块边界化开，观感不至于从「模糊」直接掉回「光斑」。
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                tint.copy(alpha = alpha * 0.30f),
                                tint.copy(alpha = alpha * 0.10f),
                                Color.Transparent
                            ),
                            center = center,
                            radius = radius * 1.6f
                        ),
                        radius = radius * 1.6f,
                        center = center
                    )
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

                // 斜向高光：跟着一起糊，玻璃才有「反光」而不是「贴上去的亮片」
                drawRect(
                    brush = Brush.linearGradient(
                        colors = listOf(Color.White.copy(alpha = 0.07f), Color.Transparent),
                        start = Offset(w * 0.1f, 0f),
                        end = Offset(w * 0.95f, h * 0.75f)
                    )
                )
            }
        }

        // 压暗层：不参与模糊，保持渐变本身的柔和过渡。
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height

            // 磨砂颗粒：固定不动，不跟着光斑漂——它模拟的是玻璃表面，
            // 有了这层，卡片和背景之间才有「隔了一层」的层次。
            drawRect(brush = noiseBrush)

            // 顶部压暗：保住左上角时钟与标题的可读性
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(Color.Black.copy(alpha = 0.62f), Color.Transparent),
                    startY = 0f,
                    endY = h * 0.32f
                )
            )
            // 底部压暗：保住列表最后几行
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.48f)),
                    startY = h * 0.55f,
                    endY = h
                )
            )
            // 全局轻压一层：模糊后的光斑整体偏亮，垫 4% 黑把文字底压稳，
            // 又不至于把通透感吃掉。
            drawRect(Color.Black.copy(alpha = 0.04f))
        }
    }
}

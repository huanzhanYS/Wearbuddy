package com.wearbuddy.nxym.presentation.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 液态玻璃只动「亮度 + 不透明度」，色相和前景色不变。
 * 这几个值一旦被改回不透明、或者背景被涂实，效果会整体消失而且很难从截图上看出原因。
 */
class GlassTest {
    private val base = colorSchemeOf("blue")
    private val glass = glassColorScheme(base)

    @Test fun containersBecomeTranslucent() {
        assertTrue(glass.surfaceContainerLow.alpha < glass.surfaceContainer.alpha)
        assertTrue(glass.surfaceContainer.alpha < glass.surfaceContainerHigh.alpha)
        assertTrue("卡片容器必须能透出背景", glass.surfaceContainer.alpha < 0.70f)
        assertTrue("弹窗不能透到读不清", glass.surfaceContainerHigh.alpha > 0.75f)
        assertTrue(glass.surfaceContainerHigh.alpha < 1f)
        // 背景改成真模糊之后，卡片不能顺势再透下去：模糊只解决色块硬边抢字，
        // 不解决对比度，遮盖力掉了文字照样糊在光斑上。
        assertTrue("卡片要够实，否则模糊也救不了文字", glass.surfaceContainer.alpha >= 0.60f)
        assertTrue("弹窗要比卡片更实", glass.surfaceContainerHigh.alpha >= glass.surfaceContainer.alpha + 0.1f)
    }

    @Test fun backgroundIsClearedSoBackdropShowsThrough() {
        // 页面自己会画 background，涂实就把渐变盖死了
        assertEquals(0f, glass.background.alpha, 0.001f)
    }

    @Test fun containersAreLiftedNotDarkened() {
        // 磨砂要「比底亮」：每个通道都不低于原色，否则光斑上会显出暗补丁
        for ((frosted, original) in listOf(
            glass.surfaceContainer to base.surfaceContainer,
            glass.surfaceContainerHigh to base.surfaceContainerHigh
        )) {
            assertTrue(frosted.red >= original.red)
            assertTrue(frosted.green >= original.green)
            assertTrue(frosted.blue >= original.blue)
        }
    }

    @Test fun foregroundsAreUntouched() {
        // 只改容器，不动文字与主题色，否则四种主题色会跑偏、对比度也会变
        assertEquals(base.primary, glass.primary)
        assertEquals(base.tertiary, glass.tertiary)
        assertEquals(base.onSurface, glass.onSurface)
        assertEquals(base.onSurfaceVariant, glass.onSurfaceVariant)
        assertEquals(base.onPrimary, glass.onPrimary)
    }

    @Test fun everyThemeUsesTheSameTransparency() {
        for (theme in listOf("blue", "green", "purple", "amber")) {
            val scheme = glassColorScheme(colorSchemeOf(theme))
            assertEquals(glass.surfaceContainer.alpha, scheme.surfaceContainer.alpha, 0.001f)
            assertEquals(glass.surfaceContainerHigh.alpha, scheme.surfaceContainerHigh.alpha, 0.001f)
            assertEquals(0f, scheme.background.alpha, 0.001f)
        }
    }
}

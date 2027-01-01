package com.wearbuddy.nxym.presentation.theme

import androidx.compose.ui.graphics.Color
import com.wearbuddy.nxym.data.CloudSettings

/**
 * 单个主题色的色阶（Material 3 Expressive 深色手表调色板）。
 */
internal data class AccentPalette(
    val primary: Color,
    val primaryDim: Color,
    val onPrimary: Color,
    val primaryContainer: Color,
    val onPrimaryContainer: Color,
    val secondary: Color,
    val secondaryDim: Color,
    val secondaryContainer: Color,
    val onSecondary: Color,
    val onSecondaryContainer: Color,
    val tertiary: Color,
    val tertiaryDim: Color,
    val tertiaryContainer: Color,
    val onTertiary: Color,
    val onTertiaryContainer: Color
)

// 参考图搜索胶囊的背景与图标色；深色容器使用配套的账号胶囊色。
val ColorBluePrimary = Color(0xFFA5C1F8)
val ColorBluePrimaryDim = Color(0xFF85A6DC)
val ColorBlueOnPrimary = Color(0xFF0E3360)
val ColorBluePrimaryContainer = Color(0xFF274574)
val ColorBlueOnPrimaryContainer = Color(0xFFCBD9F4)
val ColorBlueSecondary = Color(0xFFB9C8E5)
val ColorBlueSecondaryDim = Color(0xFF98AAC9)
val ColorBlueSecondaryContainer = Color(0xFF394764)
val ColorBlueOnSecondary = Color(0xFF20314D)
val ColorBlueOnSecondaryContainer = Color(0xFFDCE6FC)
val ColorBlueTertiary = ColorBluePrimary
val ColorBlueTertiaryDim = ColorBluePrimaryDim
val ColorBlueTertiaryContainer = ColorBluePrimaryContainer
val ColorBlueOnTertiary = ColorBlueOnPrimary
val ColorBlueOnTertiaryContainer = ColorBlueOnPrimaryContainer

internal val AccentPalettes: Map<String, AccentPalette> = linkedMapOf(
    CloudSettings.THEME_BLUE to AccentPalette(
        primary = ColorBluePrimary,
        primaryDim = ColorBluePrimaryDim,
        onPrimary = ColorBlueOnPrimary,
        primaryContainer = ColorBluePrimaryContainer,
        onPrimaryContainer = ColorBlueOnPrimaryContainer,
        secondary = ColorBlueSecondary,
        secondaryDim = ColorBlueSecondaryDim,
        secondaryContainer = ColorBlueSecondaryContainer,
        onSecondary = ColorBlueOnSecondary,
        onSecondaryContainer = ColorBlueOnSecondaryContainer,
        tertiary = ColorBlueTertiary,
        tertiaryDim = ColorBlueTertiaryDim,
        tertiaryContainer = ColorBlueTertiaryContainer,
        onTertiary = ColorBlueOnTertiary,
        onTertiaryContainer = ColorBlueOnTertiaryContainer
    ),
    CloudSettings.THEME_GREEN to AccentPalette(
        primary = Color(0xFFA5D6A7),
        primaryDim = Color(0xFF79A87D),
        onPrimary = Color(0xFF10391A),
        primaryContainer = Color(0xFF275C2C),
        onPrimaryContainer = Color(0xFFC8ECD1),
        secondary = Color(0xFFBBD0BC),
        secondaryDim = Color(0xFF829A85),
        secondaryContainer = Color(0xFF3A4A3D),
        onSecondary = Color(0xFF223327),
        onSecondaryContainer = Color(0xFFD7EBDA),
        tertiary = Color(0xFFA1D3C9),
        tertiaryDim = Color(0xFF75A49C),
        tertiaryContainer = Color(0xFF274E48),
        onTertiary = Color(0xFF0A312C),
        onTertiaryContainer = Color(0xFFC2EEE6)
    ),
    CloudSettings.THEME_PURPLE to AccentPalette(
        primary = Color(0xFFD0BCFF),
        primaryDim = Color(0xFF7F6DAA),
        onPrimary = Color(0xFF38265E),
        primaryContainer = Color(0xFF4D3D76),
        onPrimaryContainer = Color(0xFFE9DDFF),
        secondary = Color(0xFFBAC3FF),
        secondaryDim = Color(0xFF6A74AA),
        secondaryContainer = Color(0xFF3A4376),
        onSecondary = Color(0xFF232C5E),
        onSecondaryContainer = Color(0xFFDEE0FF),
        tertiary = Color(0xFFFFB77A),
        tertiaryDim = Color(0xFFA56931),
        tertiaryContainer = Color(0xFF6C3A03),
        onTertiary = Color(0xFF4C2700),
        onTertiaryContainer = Color(0xFFFFDCC2)
    ),
    CloudSettings.THEME_AMBER to AccentPalette(
        primary = Color(0xFFFFD666),
        primaryDim = Color(0xFFCCAA3D),
        onPrimary = Color(0xFF3E2D00),
        primaryContainer = Color(0xFF5B4300),
        onPrimaryContainer = Color(0xFFFFDF9E),
        secondary = Color(0xFFD9C5B8),
        secondaryDim = Color(0xFF9F8C80),
        secondaryContainer = Color(0xFF51423A),
        onSecondary = Color(0xFF352921),
        onSecondaryContainer = Color(0xFFF7E3D7),
        tertiary = Color(0xFFB3CEA5),
        tertiaryDim = Color(0xFF7F9B72),
        tertiaryContainer = Color(0xFF35502B),
        onTertiary = Color(0xFF152209),
        onTertiaryContainer = Color(0xFFD0EABE)
    ),
    CloudSettings.THEME_ROSE to AccentPalette(
        primary = Color(0xFFFFB1C8),
        primaryDim = Color(0xFFDC7E9B),
        onPrimary = Color(0xFF5E1133),
        primaryContainer = Color(0xFF7B2949),
        onPrimaryContainer = Color(0xFFFFD9E2),
        secondary = Color(0xFFE3BDC6),
        secondaryDim = Color(0xFFAB8891),
        secondaryContainer = Color(0xFF5A3F47),
        onSecondary = Color(0xFF422931),
        onSecondaryContainer = Color(0xFFFFD9E2),
        tertiary = Color(0xFFEFBD94),
        tertiaryDim = Color(0xFFB58862),
        tertiaryContainer = Color(0xFF623F20),
        onTertiary = Color(0xFF48290C),
        onTertiaryContainer = Color(0xFFFFDCC2)
    ),
    CloudSettings.THEME_CORAL to AccentPalette(
        primary = Color(0xFFFFB4A8),
        primaryDim = Color(0xFFE07D6E),
        onPrimary = Color(0xFF561E16),
        primaryContainer = Color(0xFF73342A),
        onPrimaryContainer = Color(0xFFFFDAD4),
        secondary = Color(0xFFE7BDB6),
        secondaryDim = Color(0xFFAE8882),
        secondaryContainer = Color(0xFF5D3F3B),
        onSecondary = Color(0xFF442925),
        onSecondaryContainer = Color(0xFFFFDAD4),
        tertiary = Color(0xFFDEC48C),
        tertiaryDim = Color(0xFFA68E5B),
        tertiaryContainer = Color(0xFF574419),
        onTertiary = Color(0xFF3E2E04),
        onTertiaryContainer = Color(0xFFFBE0A6)
    ),
    CloudSettings.THEME_CYAN to AccentPalette(
        primary = Color(0xFF82D3E0),
        primaryDim = Color(0xFF4EA2B0),
        onPrimary = Color(0xFF00363D),
        primaryContainer = Color(0xFF004F58),
        onPrimaryContainer = Color(0xFF9EEFFD),
        secondary = Color(0xFFB1CBD0),
        secondaryDim = Color(0xFF7C959A),
        secondaryContainer = Color(0xFF334B4F),
        onSecondary = Color(0xFF1C3438),
        onSecondaryContainer = Color(0xFFCDE7EC),
        tertiary = Color(0xFFBAC6EA),
        tertiaryDim = Color(0xFF8490B2),
        tertiaryContainer = Color(0xFF3B4664),
        onTertiary = Color(0xFF24304D),
        onTertiaryContainer = Color(0xFFDAE2FF)
    ),
    CloudSettings.THEME_ORANGE to AccentPalette(
        primary = Color(0xFFFFB784),
        primaryDim = Color(0xFFDC864B),
        onPrimary = Color(0xFF4F2500),
        primaryContainer = Color(0xFF703700),
        onPrimaryContainer = Color(0xFFFFDCC6),
        secondary = Color(0xFFE3C0A8),
        secondaryDim = Color(0xFFAA8B75),
        secondaryContainer = Color(0xFF5A412F),
        onSecondary = Color(0xFF412C1B),
        onSecondaryContainer = Color(0xFFFFDCC6),
        tertiary = Color(0xFFC8CA94),
        tertiaryDim = Color(0xFF929462),
        tertiaryContainer = Color(0xFF47491F),
        onTertiary = Color(0xFF30320A),
        onTertiaryContainer = Color(0xFFE4E6AE)
    ),
    CloudSettings.THEME_MINT to AccentPalette(
        primary = Color(0xFF86D6BC),
        primaryDim = Color(0xFF53A38B),
        onPrimary = Color(0xFF00382B),
        primaryContainer = Color(0xFF005140),
        onPrimaryContainer = Color(0xFFA2F2D7),
        secondary = Color(0xFFB2CCC2),
        secondaryDim = Color(0xFF7D968D),
        secondaryContainer = Color(0xFF334B44),
        onSecondary = Color(0xFF1D352E),
        onSecondaryContainer = Color(0xFFCEE9DE),
        tertiary = Color(0xFFA8CBE2),
        tertiaryDim = Color(0xFF7395AB),
        tertiaryContainer = Color(0xFF284B5E),
        onTertiary = Color(0xFF0D3446),
        onTertiaryContainer = Color(0xFFC4E7FF)
    ),
    CloudSettings.THEME_INDIGO to AccentPalette(
        primary = Color(0xFFBAC3FF),
        primaryDim = Color(0xFF808CE0),
        onPrimary = Color(0xFF172778),
        primaryContainer = Color(0xFF303F90),
        onPrimaryContainer = Color(0xFFDEE0FF),
        secondary = Color(0xFFC3C5DD),
        secondaryDim = Color(0xFF8D90A6),
        secondaryContainer = Color(0xFF434659),
        onSecondary = Color(0xFF2C2F42),
        onSecondaryContainer = Color(0xFFE0E1F9),
        tertiary = Color(0xFFE5BAD8),
        tertiaryDim = Color(0xFFAD85A1),
        tertiaryContainer = Color(0xFF5C3D55),
        onTertiary = Color(0xFF44263E),
        onTertiaryContainer = Color(0xFFFFD7F1)
    )
)

// 中性表面（各主题共用，默认深色手表底）
val ColorSurfaceLow = Color(0xFF14161A)
val ColorSurface = Color(0xFF1E2025)
val ColorSurfaceHigh = Color(0xFF292B31)
val ColorOnSurface = Color(0xFFE3E2E9)
val ColorOnSurfaceVariant = Color(0xFFC6C5D0)
val ColorOutline = Color(0xFF8F9099)
val ColorOutlineVariant = Color(0xFF44464E)
val ColorBackground = Color(0xFF000000)
val ColorOnBackground = Color(0xFFFFFFFF)

// 错误色（M3 标准 error 色调）
val ColorError = Color(0xFFFFB4AB)
val ColorErrorDim = Color(0xFFE18880)
val ColorErrorContainer = Color(0xFF93000A)
val ColorOnError = Color(0xFF690005)
val ColorOnErrorContainer = Color(0xFFFFDAD6)

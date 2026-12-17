package com.craft.capturespace.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Zachowane wyłącznie dla zgodności ze specyfikacją mechanics.json (test MechanicsSheetTest).
 * Interfejs użytkownika korzysta w całości ze schematu kolorów Google Material Design 3.
 */
object Palette {
    val Red = Color(0xFFD71921)
    val Yellow = Color(0xFFFFC700)
    val YellowTint = Color(0x19FFC700)
    val Blue = Color(0xFF4C94EB)
    val InputBar = Color(0xFF323232)
    val InputText = Color(0xFFF2F2F2)
}

/** Czasy animacji przejść Material 3. */
object Motion {
    const val NAV_MS = 200
    const val TAB_INDICATOR_MS = 300
    const val CARD_MS = 150
    const val BUTTON_MS = 100
    const val SHEET_MS = 200
}

/** Zaokrąglenia i wymiary kart w stylu Google Material Design 3 (16–24 dp). */
object Dimens {
    val RadiusXs = 12.dp
    val RadiusS = 16.dp
    val RadiusM = 20.dp
    val RadiusL = 24.dp
    val PageMargin = 20.dp
    val MarginDense = 16.dp
    val InputBarMin = 56.dp
    val SpectrumBar = 2.5.dp
    val SpectrumMaxHalf = 14.dp
    const val LABEL_TRACKING = 0.01f
}

/** Domyślna jasna paleta Google Material 3 (fallback dla dynamicLightColorScheme). */
val GoogleLightColorScheme = lightColorScheme(
    primary = Color(0xFF0B57D0),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD3E3FD),
    onPrimaryContainer = Color(0xFF041E49),
    secondary = Color(0xFF445E91),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFD8E2FF),
    onSecondaryContainer = Color(0xFF001A41),
    tertiary = Color(0xFF00639B),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFCEE5FF),
    onTertiaryContainer = Color(0xFF001D32),
    error = Color(0xFFB3261E),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFF9DEDC),
    onErrorContainer = Color(0xFF410E0B),
    background = Color(0xFFF8F9FD),
    onBackground = Color(0xFF1A1C20),
    surface = Color(0xFFF8F9FD),
    onSurface = Color(0xFF1A1C20),
    surfaceVariant = Color(0xFFE1E2EC),
    onSurfaceVariant = Color(0xFF44474F),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF2F4FA),
    surfaceContainer = Color(0xFFECEEF4),
    surfaceContainerHigh = Color(0xFFE5E8F0),
    surfaceContainerHighest = Color(0xFFDFE2EA),
    outline = Color(0xFF74777F),
    outlineVariant = Color(0xFFC4C6D0),
)

/** Domyślna ciemna paleta Google Material 3 (fallback dla dynamicDarkColorScheme). */
val GoogleDarkColorScheme = darkColorScheme(
    primary = Color(0xFFA8C7FA),
    onPrimary = Color(0xFF062E6F),
    primaryContainer = Color(0xFF0842A0),
    onPrimaryContainer = Color(0xFFD3E3FD),
    secondary = Color(0xFFADC6FF),
    onSecondary = Color(0xFF102F60),
    secondaryContainer = Color(0xFF2B4678),
    onSecondaryContainer = Color(0xFFD8E2FF),
    tertiary = Color(0xFF96CCFF),
    onTertiary = Color(0xFF003353),
    tertiaryContainer = Color(0xFF004A75),
    onTertiaryContainer = Color(0xFFCEE5FF),
    error = Color(0xFFF2B8B5),
    onError = Color(0xFF601410),
    errorContainer = Color(0xFF8C1D18),
    onErrorContainer = Color(0xFFF9DEDC),
    background = Color(0xFF111318),
    onBackground = Color(0xFFE2E2E9),
    surface = Color(0xFF111318),
    onSurface = Color(0xFFE2E2E9),
    surfaceVariant = Color(0xFF44474F),
    onSurfaceVariant = Color(0xFFC4C6D0),
    surfaceContainerLowest = Color(0xFF0C0E13),
    surfaceContainerLow = Color(0xFF191C22),
    surfaceContainer = Color(0xFF1E2229),
    surfaceContainerHigh = Color(0xFF282C34),
    surfaceContainerHighest = Color(0xFF333741),
    outline = Color(0xFF8E9099),
    outlineVariant = Color(0xFF44474F),
)

@Immutable
data class Tones(
    val dark: Boolean,
    val bg: Color,
    val card: Color,
    val card2: Color,
    val text: Color,
    val text2: Color,
    val text3: Color,
    val divider: Color,
    val chip: Color,
)

val LightTones = Tones(
    dark = false,
    bg = GoogleLightColorScheme.background,
    card = GoogleLightColorScheme.surfaceContainerLowest,
    card2 = GoogleLightColorScheme.surfaceContainer,
    text = GoogleLightColorScheme.onSurface,
    text2 = GoogleLightColorScheme.onSurfaceVariant,
    text3 = GoogleLightColorScheme.outline,
    divider = GoogleLightColorScheme.outlineVariant,
    chip = GoogleLightColorScheme.surfaceContainerHigh,
)

val LocalTones = staticCompositionLocalOf { LightTones }

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(12.dp),
    small = RoundedCornerShape(16.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

/** Resolves the active Material 3 ColorScheme (including Android 12+ Material You) for both Compose and Overlay Views. */
fun resolveColorScheme(
    context: android.content.Context,
    mode: Int = 0,
    dynamicColor: Boolean = true,
): androidx.compose.material3.ColorScheme {
    val dark = when (mode) {
        1 -> false
        2 -> true
        else -> (context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
    }
    return when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        dark -> GoogleDarkColorScheme
        else -> GoogleLightColorScheme
    }
}

@Composable
fun SpaceTheme(
    mode: Int = 0,
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit,
) {
    val dark = when (mode) {
        1 -> false
        2 -> true
        else -> isSystemInDarkTheme()
    }
    val context = LocalContext.current
    val scheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        dark -> GoogleDarkColorScheme
        else -> GoogleLightColorScheme
    }
    val t = Tones(
        dark = dark,
        bg = scheme.background,
        card = if (dark) scheme.surfaceContainer else scheme.surfaceContainerLowest,
        card2 = scheme.surfaceContainerHigh,
        text = scheme.onSurface,
        text2 = scheme.onSurfaceVariant,
        text3 = scheme.outline,
        divider = scheme.outlineVariant,
        chip = scheme.surfaceContainerHigh,
    )
    val f = FontFamily.Default
    val type = Typography(
        headlineMedium = TextStyle(fontFamily = f, fontWeight = FontWeight.SemiBold, fontSize = 26.sp, lineHeight = 32.sp),
        headlineSmall = TextStyle(fontFamily = f, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, lineHeight = 28.sp),
        titleLarge = TextStyle(fontFamily = f, fontWeight = FontWeight.SemiBold, fontSize = 19.sp, lineHeight = 25.sp),
        titleMedium = TextStyle(fontFamily = f, fontWeight = FontWeight.Medium, fontSize = 16.sp, lineHeight = 22.sp),
        titleSmall = TextStyle(fontFamily = f, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp),
        bodyLarge = TextStyle(fontFamily = f, fontSize = 16.sp, lineHeight = 24.sp),
        bodyMedium = TextStyle(fontFamily = f, fontSize = 14.sp, lineHeight = 21.sp),
        bodySmall = TextStyle(fontFamily = f, fontSize = 12.sp, lineHeight = 17.sp),
        labelLarge = TextStyle(fontFamily = f, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp),
        labelMedium = TextStyle(fontFamily = f, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp),
        labelSmall = TextStyle(fontFamily = f, fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 15.sp),
    )
    CompositionLocalProvider(LocalTones provides t) {
        MaterialTheme(
            colorScheme = scheme,
            typography = type,
            shapes = AppShapes,
            content = content,
        )
    }
}

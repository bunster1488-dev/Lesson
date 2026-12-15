package app.lesson.ui

import android.os.Build
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.lerp
import androidx.core.graphics.ColorUtils
import androidx.compose.ui.unit.dp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

val SubjectColors = listOf(0xFFE7E7E9,0xFFBCED8F,0xFFABC5FF,0xFFFFC78E,0xFFD6B4FF,0xFFFFB3C1,0xFF91DFD2).map { Color(it) }
val LocalLessonReducedMotion = staticCompositionLocalOf { false }
val LocalLessonHaptics = staticCompositionLocalOf { true }
internal val LocalLessonMarkColor = staticCompositionLocalOf { Color(0xFFFFB080) }

internal fun contrastingAccentText(background: Color): Color {
    val luminance = background.luminance() + 0.05f
    val blackContrast = luminance / 0.05f
    val whiteContrast = 1.05f / luminance
    return if (blackContrast >= whiteContrast) Color.Black else Color.White
}

internal fun accentAgainst(accent: Color, background: Color, minimumContrast: Float): Color {
    val backgroundLuminance = background.luminance() + .05f
    fun contrast(color: Color): Float {
        val luminance = color.luminance() + .05f
        return max(luminance, backgroundLuminance) / min(luminance, backgroundLuminance)
    }
    if (contrast(accent) >= minimumContrast) return accent
    val hsl = FloatArray(3)
    ColorUtils.RGBToHSL((accent.red * 255).roundToInt(), (accent.green * 255).roundToInt(),
        (accent.blue * 255).roundToInt(), hsl)
    val targetLightness = if (contrastingAccentText(background) == Color.Black) 0f else 1f
    fun shade(fraction: Float) =
        Color.hsl(hsl[0], hsl[1], hsl[2] + (targetLightness - hsl[2]) * fraction)
    var low = 0f
    var high = 1f
    repeat(8) {
        val fraction = (low + high) / 2f
        if (contrast(shade(fraction)) >= minimumContrast) high = fraction
        else low = fraction
    }
    return shade(high)
}

private val lightLessonAccents = listOf(
    Color(0xFF262628), Color(0xFF385F22), Color(0xFF315BA8), Color(0xFFAA4318),
    Color(0xFF7642AD), Color(0xFF9E3858), Color(0xFF006C60),
)

// A subject marker and an interface accent are different roles, even for the same preset index.
internal fun lessonAccentSeed(index: Int, dark: Boolean): Color {
    val palette = if (dark) SubjectColors else lightLessonAccents
    return when {
        index == 0 -> palette.first()
        dark && index == 3 -> Color(0xFFFFAE7A)
        else -> palette[index.coerceIn(1, palette.lastIndex)]
    }
}

internal fun lessonPrimaryAccent(accent: Color, dark: Boolean): Color {
    val backdrop = if (dark) Color(0xFF36312D) else Color(0xFFE2D9CF)
    return accentAgainst(accent, backdrop, 4.5f)
}

// Warm graphite and paper are the shared surfaces for Lesson's controls and panels.
@Composable fun LessonTheme(preferences: Preferences, content:@Composable ()->Unit) {
    val dark = preferences.theme=="amoled" || preferences.theme=="system" && isSystemInDarkTheme()
    val context = LocalContext.current
    val systemScheme = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else null
    // Auto follows Android's wallpaper palette; a custom swatch overrides the preset row.
    val customAccent = preferences.customAccentColor?.let { Color(it).copy(alpha = 1f) }
    val usesSystemAccent = customAccent == null && preferences.accent == 0
    val accent = customAccent ?: (if (usesSystemAccent) systemScheme?.primary else null)
        ?: lessonAccentSeed(preferences.accent, dark)
    val primary = lessonPrimaryAccent(accent, dark)
    val accentOnPrimary = contrastingAccentText(primary)
    val inverseSurface = if (dark) Color(0xFFEAE1D8) else Color(0xFF302B27)
    val inverseAccent = accentAgainst(
        if (usesSystemAccent) systemScheme?.inversePrimary ?: accent else accent,
        inverseSurface,
        4.5f,
    )
    val accentContainer = if (usesSystemAccent && systemScheme != null) systemScheme.primaryContainer
        else lerp(if (dark) Color(0xFF171412) else Color(0xFFFFFCF8), accent, if (dark) .20f else .14f)
    // Dynamic palette pairs can be too dim on some OEM palettes. Derive foreground from the
    // actual container luminance so no selected control renders dark text on a dark fill.
    val onAccentContainer = contrastingAccentText(accentContainer)
    val scheme = if(dark) darkColorScheme(
        primary=primary,onPrimary=accentOnPrimary,
        primaryContainer=accentContainer,onPrimaryContainer=onAccentContainer,
        secondary=Color(0xFFCCC2B8),onSecondary=Color(0xFF302A25),
        secondaryContainer=Color(0xFF2C2622),onSecondaryContainer=Color(0xFFEAE1D8),
        tertiary=Color(0xFFCEC2B6),onTertiary=Color(0xFF302A25),
        tertiaryContainer=Color(0xFF2C2622),onTertiaryContainer=Color(0xFFEAE1D8),
        background=Color.Black,onBackground=Color(0xFFF5EFE9),
        surface=Color(0xFF1B1816),onSurface=Color(0xFFF5EFE9),
        surfaceVariant=Color(0xFF28231F),onSurfaceVariant=Color(0xFFC1B7AE),
        surfaceDim=Color(0xFF0A0908),surfaceBright=Color(0xFF36312D),
        surfaceContainerLowest=Color(0xFF080706),surfaceContainerLow=Color(0xFF151311),
        surfaceContainer=Color(0xFF201C19),surfaceContainerHigh=Color(0xFF2A2521),
        surfaceContainerHighest=Color(0xFF332D29),surfaceTint=Color.Transparent,
        inverseSurface=inverseSurface,inverseOnSurface=Color(0xFF241E19),inversePrimary=inverseAccent,
        outline=Color(0xFF948981),outlineVariant=Color(0xFF403831),
        error=Color(0xFFFFB4AB),onError=Color(0xFF690005),
        errorContainer=Color(0xFF51201F),onErrorContainer=Color(0xFFFFDAD6)
    ) else lightColorScheme(
        primary=primary,onPrimary=accentOnPrimary,
        primaryContainer=accentContainer,onPrimaryContainer=onAccentContainer,
        secondary=Color(0xFF61554B),onSecondary=Color.White,
        secondaryContainer=Color(0xFFE9E0D6),onSecondaryContainer=Color(0xFF241E19),
        tertiary=Color(0xFF61554B),onTertiary=Color.White,
        tertiaryContainer=Color(0xFFE9E0D6),onTertiaryContainer=Color(0xFF241E19),
        background=Color(0xFFFAF7F2),onBackground=Color(0xFF211D19),
        surface=Color(0xFFFFFCF8),onSurface=Color(0xFF211D19),
        surfaceVariant=Color(0xFFF0EAE2),onSurfaceVariant=Color(0xFF60564D),
        surfaceDim=Color(0xFFE2D9CF),surfaceBright=Color(0xFFFFFCF8),
        surfaceContainerLowest=Color.White,surfaceContainerLow=Color(0xFFF5F0E9),
        surfaceContainer=Color(0xFFF0EAE2),surfaceContainerHigh=Color(0xFFEBE3D9),
        surfaceContainerHighest=Color(0xFFE6DDD3),surfaceTint=Color.Transparent,
        inverseSurface=inverseSurface,inverseOnSurface=Color(0xFFF5EFE9),inversePrimary=inverseAccent,
        outline=Color(0xFF7C7065),outlineVariant=Color(0xFFD8CFC5),
        error=Color(0xFFBA1A1A),onError=Color.White,
        errorContainer=Color(0xFFFFDAD6),onErrorContainer=Color(0xFF410002)
    )
    MaterialTheme(
        colorScheme=scheme,
        shapes=Shapes(
            extraSmall=RoundedCornerShape(8.dp),small=RoundedCornerShape(12.dp),
            medium=RoundedCornerShape(16.dp),large=RoundedCornerShape(24.dp),
            extraLarge=RoundedCornerShape(28.dp)
        ),
        typography = LessonTypography,
        content = {
            CompositionLocalProvider(
                LocalLessonReducedMotion provides preferences.reducedMotion,
                LocalLessonHaptics provides preferences.haptics,
                LocalLessonMarkColor provides if (dark) Color(0xFFFFB080) else Color(0xFFA04928),
                content = content
            )
        }
    )
}

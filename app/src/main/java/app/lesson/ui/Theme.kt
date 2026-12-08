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

// Define every surface role so dialogs, menus, pickers and sheets share Lesson's
// neutral palette instead of inheriting the Material default purple containers.
@Composable fun LessonTheme(preferences: Preferences, content:@Composable ()->Unit) {
    val dark = preferences.theme=="amoled" || preferences.theme=="system" && isSystemInDarkTheme()
    val lightAccents = listOf(Color(0xFF262628),Color(0xFF385F22),Color(0xFF315BA8),Color(0xFFAA4318),Color(0xFF7642AD),Color(0xFF9E3858),Color(0xFF006C60))
    val accents = if (dark) SubjectColors else lightAccents
    val context = LocalContext.current
    val systemScheme = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else null
    // Auto follows Android's wallpaper palette; a custom swatch overrides the preset row.
    val customAccent = preferences.customAccentColor?.let { Color(it).copy(alpha = 1f) }
    val usesSystemAccent = customAccent == null && preferences.accent == 0
    val accent = customAccent ?: if (usesSystemAccent) systemScheme?.primary ?: accents.first()
        else if (dark && preferences.accent == 3) Color(0xFFFFAE7A)
        else accents[preferences.accent.coerceIn(1, accents.lastIndex)]
    // Primary is used on buttons, links, and icons over all of Lesson's neutral surfaces.
    val accentBackdrop = if (dark) Color(0xFF333336) else Color(0xFFDEDEE2)
    val primary = accentAgainst(accent, accentBackdrop, 4.5f)
    val accentOnPrimary = contrastingAccentText(primary)
    val inverseSurface = if (dark) Color(0xFFE5E5E7) else Color(0xFF2D2D31)
    val inverseAccent = accentAgainst(
        if (usesSystemAccent) systemScheme?.inversePrimary ?: accent else accent,
        inverseSurface,
        4.5f,
    )
    val accentContainer = if (usesSystemAccent && systemScheme != null) systemScheme.primaryContainer
        else lerp(if (dark) Color(0xFF141416) else Color.White, accent, if (dark) .20f else .14f)
    // Dynamic palette pairs can be too dim on some OEM palettes. Derive foreground from the
    // actual container luminance so no selected control renders dark text on a dark fill.
    val onAccentContainer = contrastingAccentText(accentContainer)
    val scheme = if(dark) darkColorScheme(
        primary=primary,onPrimary=accentOnPrimary,
        primaryContainer=accentContainer,onPrimaryContainer=onAccentContainer,
        secondary=Color(0xFFC6C6CA),onSecondary=Color(0xFF2B2B2F),
        secondaryContainer=Color(0xFF29292D),onSecondaryContainer=Color(0xFFE4E4E8),
        tertiary=Color(0xFFC8C8CC),onTertiary=Color(0xFF2B2B2F),
        tertiaryContainer=Color(0xFF29292D),onTertiaryContainer=Color(0xFFE4E4E8),
        background=Color.Black,onBackground=Color(0xFFF2F2F4),
        surface=Color(0xFF19191C),onSurface=Color(0xFFF2F2F4),
        surfaceVariant=Color(0xFF252529),onSurfaceVariant=Color(0xFFB8B8BF),
        surfaceDim=Color(0xFF09090B),surfaceBright=Color(0xFF333336),
        surfaceContainerLowest=Color(0xFF050507),surfaceContainerLow=Color(0xFF151518),
        surfaceContainer=Color(0xFF1D1D21),surfaceContainerHigh=Color(0xFF26262B),
        surfaceContainerHighest=Color(0xFF303036),surfaceTint=Color.Transparent,
        inverseSurface=inverseSurface,inverseOnSurface=Color(0xFF202023),inversePrimary=inverseAccent,
        outline=Color(0xFF85858D),outlineVariant=Color(0xFF39393F),
        error=Color(0xFFFFB4AB),onError=Color(0xFF690005),
        errorContainer=Color(0xFF51201F),onErrorContainer=Color(0xFFFFDAD6)
    ) else lightColorScheme(
        primary=primary,onPrimary=accentOnPrimary,
        primaryContainer=accentContainer,onPrimaryContainer=onAccentContainer,
        secondary=Color(0xFF5B5B63),onSecondary=Color.White,
        secondaryContainer=Color(0xFFE3E3E7),onSecondaryContainer=Color(0xFF202023),
        tertiary=Color(0xFF5B5B63),onTertiary=Color.White,
        tertiaryContainer=Color(0xFFE3E3E7),onTertiaryContainer=Color(0xFF202023),
        background=Color(0xFFF7F7F8),onBackground=Color(0xFF1C1C1F),
        surface=Color.White,onSurface=Color(0xFF1C1C1F),
        surfaceVariant=Color(0xFFEEEEF0),onSurfaceVariant=Color(0xFF5E5E65),
        surfaceDim=Color(0xFFDEDEE2),surfaceBright=Color.White,
        surfaceContainerLowest=Color.White,surfaceContainerLow=Color(0xFFF6F6F8),
        surfaceContainer=Color(0xFFF0F0F3),surfaceContainerHigh=Color(0xFFEAEAED),
        surfaceContainerHighest=Color(0xFFE4E4E8),surfaceTint=Color.Transparent,
        inverseSurface=Color(0xFF2D2D31),inverseOnSurface=Color(0xFFF2F2F4),
        inversePrimary=if(usesSystemAccent) systemScheme?.inversePrimary ?: Color(0xFFE7E7E9) else accent,
        outline=Color(0xFF75757D),outlineVariant=Color(0xFFD6D6DC),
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
                content = content
            )
        }
    )
}

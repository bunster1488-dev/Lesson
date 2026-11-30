package app.lesson.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp

val SubjectColors = listOf(0xFFE7E7E9,0xFFBCED8F,0xFFABC5FF,0xFFFFC78E,0xFFD6B4FF,0xFFFFB3C1,0xFF91DFD2).map { Color(it) }
val LocalLessonReducedMotion = staticCompositionLocalOf { false }

// Define every surface role so dialogs, menus, pickers and sheets share Lesson's
// neutral palette instead of inheriting the Material default purple containers.
@Composable fun LessonTheme(preferences: Preferences, content:@Composable ()->Unit) {
    val dark = preferences.theme=="amoled" || preferences.theme=="system" && isSystemInDarkTheme()
    val lightAccents = listOf(Color(0xFF262628),Color(0xFF385F22),Color(0xFF315BA8),Color(0xFF855000),Color(0xFF7642AD),Color(0xFF9E3858),Color(0xFF006C60))
    val accents = if(dark) SubjectColors else lightAccents
    val accent = accents[preferences.accent.coerceIn(0,accents.lastIndex)]
    val scheme = if(dark) darkColorScheme(
        primary=accent,onPrimary=Color(0xFF171719),
        primaryContainer=lerp(Color(0xFF141416),accent,.10f),onPrimaryContainer=accent,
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
        inverseSurface=Color(0xFFE5E5E7),inverseOnSurface=Color(0xFF202023),
        inversePrimary=lightAccents[preferences.accent.coerceIn(0,lightAccents.lastIndex)],
        outline=Color(0xFF85858D),outlineVariant=Color(0xFF39393F),
        error=Color(0xFFFFB4AB),onError=Color(0xFF690005),
        errorContainer=Color(0xFF51201F),onErrorContainer=Color(0xFFFFDAD6)
    ) else lightColorScheme(
        primary=accent,onPrimary=Color.White,
        primaryContainer=lerp(Color.White,accent,.08f),onPrimaryContainer=accent,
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
        inversePrimary=if(preferences.accent==0) Color(0xFFE7E7E9) else SubjectColors[preferences.accent.coerceIn(0,SubjectColors.lastIndex)],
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
        content = { CompositionLocalProvider(LocalLessonReducedMotion provides preferences.reducedMotion, content = content) }
    )
}

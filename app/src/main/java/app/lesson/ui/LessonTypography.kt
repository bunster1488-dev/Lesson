package app.lesson.ui

import androidx.compose.material3.Typography
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import app.lesson.R

private val lessonWeights = listOf(
    FontWeight.Light, FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold
)

@OptIn(ExperimentalTextApi::class)
private fun variableFamily(resource: Int): FontFamily = FontFamily(
    lessonWeights.map { weight ->
        Font(
            resId = resource,
            weight = weight,
            variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight))
        )
    }
)

private val unbounded = variableFamily(R.font.unbounded_variable)
@OptIn(ExperimentalTextApi::class)
private fun googleSansFamily(width: Float, opticalSize: androidx.compose.ui.unit.TextUnit): FontFamily = FontFamily(
    lessonWeights.map { weight ->
        Font(
            resId = R.font.google_sans_flex_variable,
            weight = weight,
            variationSettings = FontVariation.Settings(
                weight, FontStyle.Normal,
                FontVariation.width(width),
                FontVariation.opticalSizing(opticalSize)
            )
        )
    }
)
private val googleSansBody = googleSansFamily(100f, 16.sp)
private val googleSansSmall = googleSansFamily(96f, 12.sp)
private val googleSansLabel = googleSansFamily(93f, 12.sp)
private val defaults = Typography()

internal val LessonTypography = Typography(
    displayLarge = defaults.displayLarge.copy(fontFamily = unbounded, fontWeight = FontWeight.SemiBold),
    displayMedium = defaults.displayMedium.copy(fontFamily = unbounded, fontWeight = FontWeight.SemiBold),
    displaySmall = defaults.displaySmall.copy(fontFamily = unbounded, fontWeight = FontWeight.SemiBold),
    headlineLarge = defaults.headlineLarge.copy(fontFamily = unbounded, fontWeight = FontWeight.SemiBold),
    headlineMedium = defaults.headlineMedium.copy(fontFamily = unbounded, fontWeight = FontWeight.SemiBold),
    headlineSmall = defaults.headlineSmall.copy(fontFamily = unbounded, fontWeight = FontWeight.SemiBold),
    titleLarge = defaults.titleLarge.copy(fontFamily = unbounded, fontWeight = FontWeight.SemiBold),
    titleMedium = defaults.titleMedium.copy(fontFamily = unbounded, fontWeight = FontWeight.SemiBold),
    titleSmall = defaults.titleSmall.copy(fontFamily = unbounded, fontWeight = FontWeight.SemiBold),
    bodyLarge = defaults.bodyLarge.copy(fontFamily = googleSansBody, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = defaults.bodyMedium.copy(fontFamily = googleSansBody, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = defaults.bodySmall.copy(fontFamily = googleSansSmall, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 18.sp),
    labelLarge = defaults.labelLarge.copy(fontFamily = googleSansLabel, fontWeight = FontWeight.Medium),
    labelMedium = defaults.labelMedium.copy(fontFamily = googleSansLabel, fontWeight = FontWeight.Medium),
    labelSmall = defaults.labelSmall.copy(fontFamily = googleSansLabel, fontWeight = FontWeight.Medium)
)

package app.lesson.ui

import androidx.compose.material3.Typography
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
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

private val manrope = variableFamily(R.font.manrope_variable)
private val inter = variableFamily(R.font.inter_variable)
private val defaults = Typography()

internal val LessonTypography = Typography(
    displayLarge = defaults.displayLarge.copy(fontFamily = manrope, fontWeight = FontWeight.SemiBold),
    displayMedium = defaults.displayMedium.copy(fontFamily = manrope, fontWeight = FontWeight.SemiBold),
    displaySmall = defaults.displaySmall.copy(fontFamily = manrope, fontWeight = FontWeight.SemiBold),
    headlineLarge = defaults.headlineLarge.copy(fontFamily = manrope, fontWeight = FontWeight.SemiBold),
    headlineMedium = defaults.headlineMedium.copy(fontFamily = manrope, fontWeight = FontWeight.SemiBold),
    headlineSmall = defaults.headlineSmall.copy(fontFamily = manrope, fontWeight = FontWeight.SemiBold),
    titleLarge = defaults.titleLarge.copy(fontFamily = manrope, fontWeight = FontWeight.SemiBold),
    titleMedium = defaults.titleMedium.copy(fontFamily = manrope, fontWeight = FontWeight.SemiBold),
    titleSmall = defaults.titleSmall.copy(fontFamily = manrope, fontWeight = FontWeight.SemiBold),
    bodyLarge = defaults.bodyLarge.copy(fontFamily = inter, fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = defaults.bodyMedium.copy(fontFamily = inter, fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = defaults.bodySmall.copy(fontFamily = inter, fontSize = 12.sp, lineHeight = 18.sp),
    labelLarge = defaults.labelLarge.copy(fontFamily = inter),
    labelMedium = defaults.labelMedium.copy(fontFamily = inter),
    labelSmall = defaults.labelSmall.copy(fontFamily = inter)
)

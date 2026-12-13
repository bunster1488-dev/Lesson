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

private val lessonDisplay = variableFamily(R.font.lesson_fold_display)
private val lessonSans = variableFamily(R.font.lesson_fold_sans)
internal val LessonCodeFont = variableFamily(R.font.lesson_fold_mono)
internal val LessonFormulaFont = lessonSans
private val defaults = Typography()

internal val LessonTypography = Typography(
    displayLarge = defaults.displayLarge.copy(fontFamily = lessonDisplay, fontWeight = FontWeight.SemiBold),
    displayMedium = defaults.displayMedium.copy(fontFamily = lessonDisplay, fontWeight = FontWeight.SemiBold),
    displaySmall = defaults.displaySmall.copy(fontFamily = lessonDisplay, fontWeight = FontWeight.SemiBold),
    headlineLarge = defaults.headlineLarge.copy(fontFamily = lessonDisplay, fontWeight = FontWeight.SemiBold),
    headlineMedium = defaults.headlineMedium.copy(fontFamily = lessonDisplay, fontWeight = FontWeight.SemiBold),
    headlineSmall = defaults.headlineSmall.copy(fontFamily = lessonDisplay, fontWeight = FontWeight.SemiBold),
    titleLarge = defaults.titleLarge.copy(fontFamily = lessonSans, fontWeight = FontWeight.Bold, lineHeight = 28.sp),
    titleMedium = defaults.titleMedium.copy(fontFamily = lessonSans, fontWeight = FontWeight.Bold, fontSize = 19.sp, lineHeight = 25.sp),
    titleSmall = defaults.titleSmall.copy(fontFamily = lessonSans, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 20.sp),
    bodyLarge = defaults.bodyLarge.copy(fontFamily = lessonSans, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = defaults.bodyMedium.copy(fontFamily = lessonSans, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = defaults.bodySmall.copy(fontFamily = lessonSans, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 18.sp),
    labelLarge = defaults.labelLarge.copy(fontFamily = lessonSans, fontWeight = FontWeight.Medium),
    labelMedium = defaults.labelMedium.copy(fontFamily = lessonSans, fontWeight = FontWeight.Medium),
    labelSmall = defaults.labelSmall.copy(fontFamily = lessonSans, fontWeight = FontWeight.Medium)
)

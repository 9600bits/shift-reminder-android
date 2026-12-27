package com.shiftreminder.app

import androidx.compose.material3.Typography
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight

// MiSans VF uses a 150–700 axis. Its Regular instance is 330, not 400.
@OptIn(ExperimentalTextApi::class)
private val miSans =
    FontFamily(
        listOf(330, 380, 520, 630).mapIndexed { index, axis ->
            Font(
                R.font.misans,
                weight = FontWeight(400 + index * 100),
                variationSettings = FontVariation.Settings(FontVariation.weight(axis)),
            )
        }
    )

val miTypography =
    Typography().run {
        copy(
            displayLarge = displayLarge.copy(fontFamily = miSans),
            displayMedium = displayMedium.copy(fontFamily = miSans),
            displaySmall = displaySmall.copy(fontFamily = miSans),
            headlineLarge = headlineLarge.copy(fontFamily = miSans),
            headlineMedium = headlineMedium.copy(fontFamily = miSans),
            headlineSmall = headlineSmall.copy(fontFamily = miSans),
            titleLarge = titleLarge.copy(fontFamily = miSans),
            titleMedium = titleMedium.copy(fontFamily = miSans),
            titleSmall = titleSmall.copy(fontFamily = miSans),
            bodyLarge = bodyLarge.copy(fontFamily = miSans),
            bodyMedium = bodyMedium.copy(fontFamily = miSans),
            bodySmall = bodySmall.copy(fontFamily = miSans),
            labelLarge = labelLarge.copy(fontFamily = miSans),
            labelMedium = labelMedium.copy(fontFamily = miSans),
            labelSmall = labelSmall.copy(fontFamily = miSans),
        )
    }

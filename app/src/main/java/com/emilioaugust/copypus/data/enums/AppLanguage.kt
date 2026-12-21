package com.emilioaugust.copypus.data.enums

import androidx.annotation.StringRes
import com.emilioaugust.copypus.R

enum class AppLanguage(val code: String, @StringRes val titleRes: Int) {
    ENGLISH("en", R.string.english_lng),
    RUSSIAN("ru", R.string.russian_lng),
    SPANISH("es", R.string.spanish_lng),
    BRAZILIAN_PORTUGUESE("pt-BR", R.string.brazilian_portuguese),
    ITALIAN("it", R.string.italian)
}
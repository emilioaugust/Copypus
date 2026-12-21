package com.emilioaugust.copypus.data.enums

import androidx.annotation.StringRes
import com.emilioaugust.copypus.R

enum class HistoryChip(@StringRes var title: Int) {
    ALL(R.string.all),
    TEXT(R.string.text),
    CODE(R.string.code),
    LINK(R.string.links),
    PHONE(R.string.phone),
    EMAIL(R.string.email),
    NUMBER(R.string.numbers)
}
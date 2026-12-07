package com.emilioaugust.copypus.data.enums

import android.graphics.drawable.Drawable

data class AppInfo(
    val appName: String,
    val packageName: String,
    val icon: Drawable,
    val isExcluded: Boolean = false
)
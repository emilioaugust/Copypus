package com.emilioaugust.copypus.utils

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.text.TextUtils
import android.widget.Toast
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Tag
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import com.emilioaugust.copypus.R
import com.emilioaugust.copypus.service.ClipboardAccessibilityService
import com.emilioaugust.copypus.data.enums.ClipboardType
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

// FORMAT TIME

fun formatTime(timestamp: Long): String {
    val formatter = SimpleDateFormat("HH:mm", Locale.getDefault())
    return formatter.format(Date(timestamp))
}

fun formatSectionTitle(timestamp: Long, context: Context): String {
    val now = Calendar.getInstance()
    val itemDate = Calendar.getInstance()

    itemDate.timeInMillis = timestamp
    return when {
        isSameDay(now, itemDate) -> { context.getString(R.string.today_section) }
        isYesterday(now, itemDate) -> { context.getString(R.string.yesterday_section) }
        else -> {
            DateFormat.getDateInstance(
                DateFormat.MEDIUM,
                context.resources.configuration.locales[0]
            ).format(Date(timestamp))
        }
    }
}

fun isSameDay(first: Calendar, second: Calendar): Boolean {
    return first.get(Calendar.YEAR) == second.get(Calendar.YEAR)
            && first.get(Calendar.DAY_OF_YEAR) == second.get(Calendar.DAY_OF_YEAR)
}

fun isYesterday(today: Calendar, itemDate: Calendar): Boolean {
    val yesterday = Calendar.getInstance()
    yesterday.add(Calendar.DAY_OF_YEAR, -1)
    return isSameDay(yesterday, itemDate)
}

// TYPE
fun detectClipboardType(text: String): ClipboardType {
    val value = text.trim()
    val lower = value.lowercase()

    // LINK
    if (
        lower.startsWith("http://") ||
        lower.startsWith("https://") ||
        lower.startsWith("www.")
    ) {
        return ClipboardType.LINK
    }

    // EMAIL
    val emailRegex = Regex(
        """^[A-Z0-9._%+-]+@[A-Z0-9.-]+\.[A-Z]{2,}$""",
        RegexOption.IGNORE_CASE
    )

    if (emailRegex.matches(value)) {
        return ClipboardType.EMAIL
    }

    // PHONE
    val phoneCandidate = value.replace(Regex("""[\s().-]"""), "")

    val phoneRegex = Regex("""^\+?[0-9]{7,15}$""")

    if (phoneRegex.matches(phoneCandidate) &&
        phoneCandidate.count { it.isDigit() } >= 7
    ) {
        return ClipboardType.PHONE
    }

    // NUMBER
    if (value.matches(Regex("""^[+-]?\d+([.,]\d+)?$"""))) {
        return ClipboardType.NUMBER
    }

    // CODE
    val codeKeywords = listOf(
        "fun ", "class ", "val ", "var ", "const ", "import ",
        "public ", "private ", "return ", "if(", "if (",
        "else", "{", "}", ";", "<?php", "console.log",
        "println", "system.out", "#include", "def ",
        "print(", "select ", "insert ", "update "
    )

    if (codeKeywords.any { lower.contains(it) }) {
        return ClipboardType.CODE
    }

    return ClipboardType.TEXT
}


// SYSTEM
fun isPostNotificationsGranted(context: Context): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    } else {
        true
    }
}

fun checkNotificationEnabled(activity: Activity) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        if (ContextCompat.checkSelfPermission(
                activity,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(
                activity,
                arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                1001
            )
        }
    }
}

fun isBatteryOptimizationIgnored(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
        return true
    }

    val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager

    return pm.isIgnoringBatteryOptimizations(context.packageName)
}

@SuppressLint("BatteryLife")
fun requestIgnoreBatteryOptimization(context: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
        return
    }

    val packageUri = "package:${context.packageName}".toUri()

    try {
        val intent = Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            packageUri
        )

        context.startActivity(intent)

    } catch (e: ActivityNotFoundException) {

        try {
            val intent = Intent(
                Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS
            )

            context.startActivity(intent)

        } catch (e: ActivityNotFoundException) {
        }
    } catch (e: SecurityException) {

    }
}

fun isAccessibilityServiceEnabled(context: Context): Boolean {
    val expectedComponent = ComponentName(
        context,
        ClipboardAccessibilityService::class.java
    )

    val enabledServices = Settings.Secure.getString(
        context.contentResolver,
        Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
    ) ?: return false

    val splitter = TextUtils.SimpleStringSplitter(':')
    splitter.setString(enabledServices)

    while (splitter.hasNext()) {
        val component = ComponentName.unflattenFromString(splitter.next())
        if (component == expectedComponent) {
            return true
        }
    }
    return false
}

fun isOverlayPermissionGranted(context: Context): Boolean {
    return Settings.canDrawOverlays(context)
}

// OPENING
fun openClipboardContent(
    context: Context,
    text: String,
    type: ClipboardType
) {
    when (type) {
        ClipboardType.LINK -> openLink(context, text)

        ClipboardType.EMAIL -> {
            val intent = Intent(
                Intent.ACTION_SENDTO,
                "mailto:${text.trim()}".toUri()
            )

            try {
                context.startActivity(intent)
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(
                    context,
                    context.getString(R.string.no_email_app_found),
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
        else -> Unit
    }
}


fun openLink(context: Context, text: String) {
    val url = text.trim().let {
        if (it.startsWith("www.", ignoreCase = true)) {
            "https://$it"
        } else {
            it
        }
    }

    val uri = url.toUri()

    if (uri.scheme !in listOf("http", "https") || uri.host.isNullOrBlank()) {
        return
    }

    val intent = Intent(Intent.ACTION_VIEW, uri).apply {
        addCategory(Intent.CATEGORY_BROWSABLE)
    }

    try {
        context.startActivity(intent)
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(
            context,
            context.getString(R.string.no_browser_found),
            Toast.LENGTH_SHORT
        ).show()
    }
}

// CLIPBOARD TYPE ICON
fun ClipboardType.toIcon(): ImageVector {
    return when (this) {
        ClipboardType.LINK -> Icons.Default.Link
        ClipboardType.CODE -> Icons.Default.Code
        ClipboardType.EMAIL -> Icons.Default.Email
        ClipboardType.PHONE -> Icons.Default.Phone
        ClipboardType.NUMBER -> Icons.Default.Tag
        ClipboardType.TEXT -> Icons.Default.TextFields
        ClipboardType.IMAGE -> Icons.Default.Image
    }
}

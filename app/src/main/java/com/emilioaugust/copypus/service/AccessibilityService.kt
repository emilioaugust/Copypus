package com.emilioaugust.copypus.service

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.app.ActivityOptions
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.emilioaugust.copypus.data.repository.ClipboardRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import com.emilioaugust.copypus.R
import com.emilioaugust.copypus.SaveClipboardActivity
import com.emilioaugust.copypus.data.database.AppDatabase
import com.emilioaugust.copypus.data.datastore.SettingsDataStore
import com.emilioaugust.copypus.data.entity.ClipboardItem
import com.emilioaugust.copypus.data.repository.SnippetRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlin.collections.emptySet

object ServiceLocator {
    @Volatile private var initialized = false
    lateinit var repository: ClipboardRepository
        private set

    lateinit var snippetRepository: SnippetRepository
        private set

    fun init(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            val db = AppDatabase.getInstance(context.applicationContext)
            repository = ClipboardRepository(context.applicationContext, db.clipboardDao())
            snippetRepository = SnippetRepository(context.applicationContext, db.snippetDao())
            initialized = true
        }
    }
}

@SuppressLint("AccessibilityPolicy")
class ClipboardAccessibilityService : AccessibilityService() {

    private val defaultLauncherPackage: String? by lazy {
        val intent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
        }
        packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
            ?.activityInfo?.packageName
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val repository: ClipboardRepository
        get() {
            ServiceLocator.init(applicationContext)
            return ServiceLocator.repository
        }

    @Volatile private var lastSelectedText: String? = null
    @Volatile private var lastSelectedPackage: String? = null

    @Volatile private var lastSelectedAt: Long = 0L

    @Volatile private var isReplacingText = false

    private var quickPasteOverlay: QuickPasteOverlay? = null

    private var quickPasteDismissedByUser = false

    private var quickPasteItems: List<ClipboardItem> = emptyList()

    private var quickPasteEnabled = false

    private var quickPasteJob: Job? = null

    private var lastFocusedNodeId: String? = null

    private val quickPasteHandler = Handler(Looper.getMainLooper())

    private val hideQuickPasteRunnable = Runnable {
        quickPasteOverlay?.hide()
    }

    private val updateQuickPasteRunnable = Runnable {
        updateQuickPasteForFocusedField()
    }

    private val SELECTION_TTL_MS = 60_000L // 60 sec

    private val SNIPPET_REPLACE_DELAY_MS = 1000L // 1 sec

    private val snippetRegex = Regex(""";;([\p{L}0-9_\-]{1,32})""")

    private val pendingReplacements = mutableMapOf<String, Runnable>()

    private val settingsDataStore by lazy { SettingsDataStore(this) }

    @Volatile
    private var excludedPackagesSet: Set<String> = emptySet()


    private val handler = Handler(Looper.getMainLooper())
    private var pendingSave: Runnable? = null

    companion object {
        private const val TAG = "ClipAlly"
        private const val SAVE_DELAY_MS = 700L

        private val COPY_LABELS = setOf(
            "copy", "copy to clipboard", "copy link", "copy url",
            "copy image", "copy photo", "copy picture",

            "копировать", "скопировать", "копировать ссылку",
            "копировать изображение", "копировать картинку",

            "kopieren", "link kopieren", "bild kopieren",

            "copiar", "copiar enlace", "copiar imagen",

            "copier", "copier le lien", "copier l'image",

            "copia", "copia link", "copia immagine",

            "kopiuj", "kopiuj link",

            "复制", "复制链接", "复制图片",

            "コピー", "リンクをコピー", "画像をコピー",

            "복사", "링크 복사", "이미지 복사",

            "kopyala", "bağlantıyı kopyala"
        )

        private val COPY_VIEW_IDS = setOf(
            "copy", "action_copy", "menu_copy",
            "text_copy", "copy_text", "copy_link",
            "action_copy_link", "copy_image", "action_copy_image"
        )
    }

    private lateinit var copyLabel: String
    private lateinit var cutLabel: String


    override fun onServiceConnected() {
        super.onServiceConnected()

        copyLabel = getString(android.R.string.copy).lowercase()
        cutLabel = getString(android.R.string.cut).lowercase()

        ClipboardForegroundService.start(this)

        scope.launch {
            settingsDataStore.excludedPackagesFlow.collect { exclusions ->
                excludedPackagesSet = exclusions
            }
        }

        ServiceLocator.init(applicationContext)

        quickPasteOverlay = QuickPasteOverlay(
            service = this,
            onItemSelected = { item ->
                item.text?.let { text ->
                    insertQuickPasteText(text)
                }
            },
            onDismiss = {
                quickPasteDismissedByUser = true

                quickPasteHandler.removeCallbacks(hideQuickPasteRunnable)
                quickPasteOverlay?.hide()
            }
        )

        scope.launch {
            settingsDataStore.quickPasteEnabledFlow.collect { enabled ->
                quickPasteEnabled = enabled

                withContext(Dispatchers.Main) {
                    if (!enabled) {
                        quickPasteHandler.removeCallbacksAndMessages(null)
                        quickPasteOverlay?.hide()
                        quickPasteDismissedByUser = false
                        lastFocusedNodeId = null
                    }
                }
            }
        }

        scope.launch {
            ServiceLocator.repository
                .observeRecentTextItems()
                .collect { items ->
                    withContext(Dispatchers.Main) {
                        quickPasteItems = items

                        quickPasteOverlay?.update(quickPasteItems)

                        if (quickPasteEnabled) {
                            updateQuickPasteForFocusedField()
                        } else {
                            quickPasteOverlay?.hide()
                        }
                    }
                }
        }
    }


    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event ?: return

        val pkg = event.packageName?.toString() ?: return

        if (pkg == packageName) return

        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val isLauncher = pkg == defaultLauncherPackage
            val isSystemUi = pkg == "com.android.systemui"
            val isRealApp = isRealApp(pkg)

            if (!isLauncher && !isSystemUi && isRealApp) {
                scope.launch {
                    settingsDataStore.setLastActivePackage(pkg)
                }
            }
        }

        if (pkg in excludedPackagesSet) {
            cancelPendingSave()

            lastSelectedText = null
            lastSelectedPackage = null
            lastSelectedAt = 0L

            quickPasteHandler.removeCallbacks(updateQuickPasteRunnable)
            quickPasteOverlay?.hide()
            return
        }

        if (quickPasteEnabled) {
            when (event.eventType) {

                AccessibilityEvent.TYPE_VIEW_FOCUSED,
                AccessibilityEvent.TYPE_VIEW_CLICKED -> {
                    quickPasteDismissedByUser = false

                    quickPasteHandler.removeCallbacks(updateQuickPasteRunnable)
                    quickPasteHandler.postDelayed(
                        updateQuickPasteRunnable,
                        150L
                    )
                }

                AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                    quickPasteHandler.removeCallbacks(updateQuickPasteRunnable)
                    quickPasteHandler.postDelayed(
                        updateQuickPasteRunnable,
                        250L
                    )
                }

                AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED -> {
                    handleQuickPasteTextChanged(event)
                }
            }
        }

        scope.launch {
            if (!isMonitoringEnabled()) {
                cancelPendingSave()

                lastSelectedText = null
                lastSelectedPackage = null
                lastSelectedAt = 0L

                return@launch
            }

            withContext(Dispatchers.Main) {
                when (event.eventType) {

                    AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED -> {
                        handleTextSelection(event)
                    }

                    AccessibilityEvent.TYPE_VIEW_CLICKED -> {
                        handleClick(event)
                    }

                    AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED -> {
                        handleTextFieldEvent(event)
                    }
                }
            }
        }
    }


    private fun updateQuickPasteForFocusedField() {
        if (!quickPasteEnabled || quickPasteDismissedByUser) {
            quickPasteOverlay?.hide()
            return
        }

        if (quickPasteItems.isEmpty()) {
            quickPasteOverlay?.hide()
            return
        }

        val root = rootInActiveWindow ?: run {
            quickPasteOverlay?.hide()
            return
        }

        try {
            val target = root.findFocus(
                AccessibilityNodeInfo.FOCUS_INPUT
            ) ?: run {
                quickPasteOverlay?.hide()
                return
            }

            try {
                if (!target.isEditable || target.isPassword) {
                    quickPasteOverlay?.hide()
                    return
                }

                val packageName = target.packageName?.toString()

                if (packageName == null || packageName in excludedPackagesSet) {
                    quickPasteOverlay?.hide()
                    return
                }

                val bounds = Rect()
                target.getBoundsInScreen(bounds)

                if (bounds.isEmpty) {
                    quickPasteOverlay?.hide()
                    return
                }

                val fieldId = buildString {
                    append(packageName)
                    append("|")
                    append(target.windowId)
                    append("|")
                    append(target.viewIdResourceName.orEmpty())
                    append("|")
                    append(bounds.left)
                    append(",")
                    append(bounds.top)
                    append(",")
                    append(bounds.right)
                    append(",")
                    append(bounds.bottom)
                }

                lastFocusedNodeId = fieldId

                quickPasteOverlay?.show(
                    items = quickPasteItems,
                    anchorBounds = bounds
                )

            } finally {
                target.recycle()
            }
        } finally {
            root.recycle()
        }
    }

    @SuppressLint("ServiceCast")
    private fun insertQuickPasteText(text: String) {
        if (text.isBlank()) return

        val root = rootInActiveWindow ?: return

        try {
            val target = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return

            try {
                if (!target.isEditable || target.isPassword) return

                val currentPackage = target.packageName?.toString()
                if (currentPackage == null || currentPackage in excludedPackagesSet) return

                val clipboardManager = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboardManager.setPrimaryClip(ClipData.newPlainText("Copypus", text))

                val pasted = target.performAction(AccessibilityNodeInfo.ACTION_PASTE)
                if (pasted) {
                    quickPasteOverlay?.hide()
                }
            } finally {
                target.recycle()
            }
        } finally {
            root.recycle()
        }
    }

    private fun handleQuickPasteTextChanged(event: AccessibilityEvent) {
        if (!quickPasteEnabled || quickPasteDismissedByUser) return

        updateQuickPasteForFocusedField()
    }

    private fun handleTextFieldEvent(event: AccessibilityEvent) {
        if (isReplacingText) return

        val source = event.source ?: return
        if (!source.isEditable) return
        if (!source.isFocused && event.eventType == AccessibilityEvent.TYPE_VIEW_FOCUSED) return

        val text = source.text?.toString() ?: return
        if (text.isEmpty()) return

        val match = snippetRegex.find(text) ?: return
        val snippetKey = match.groupValues[1]
        val nodeKey = buildNodeKey(source, event.packageName?.toString())

        pendingReplacements.remove(nodeKey)?.let { handler.removeCallbacks(it) }

        val runnable = Runnable {
            pendingReplacements.remove(nodeKey)
            performSnippetReplacement(source, snippetKey)
        }
        pendingReplacements[nodeKey] = runnable
        handler.postDelayed(runnable, SNIPPET_REPLACE_DELAY_MS)

    }

    private fun buildNodeKey(node: AccessibilityNodeInfo, pkg: String?): String {
        val viewId = node.viewIdResourceName ?: ""
        return "$pkg|$viewId|${node.windowId}|${node.hashCode()}"
    }

    private fun performSnippetReplacement(
        node: AccessibilityNodeInfo,
        snippetKey: String
    ) {
        scope.launch {
            val replacement = loadSnippetValue(snippetKey) ?: return@launch
            withContext(Dispatchers.Main) {
                try {
                    val currentText = runCatching { node.text?.toString() }.getOrNull()
                    if (currentText.isNullOrEmpty()) {
                        Log.d(TAG, "node dead, skip replace")
                        return@withContext
                    }
                    val match = snippetRegex.find(currentText) ?: return@withContext
                    val newText = currentText.replaceRange(match.range, replacement)
                    val args = Bundle().apply {
                        putCharSequence(
                            AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                            newText
                        )
                    }
                    isReplacingText = true
                    val ok = node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
                    handler.postDelayed({ isReplacingText = false }, 300L)
                } catch (e: Exception) {
                    isReplacingText = false
                    Log.e(TAG, "Snippet replace failed", e)
                }
            }
        }
    }

    private suspend fun loadSnippetValue(key: String): String? {
        return withContext(Dispatchers.IO) {
            try {
                ServiceLocator.init(applicationContext)
                ServiceLocator.snippetRepository.findValueByKey(key)
            } catch (e: Exception) {
                null
            }
        }
    }

    private fun handleTextSelection(event: AccessibilityEvent) {
        val pkg = event.packageName?.toString()

        val eventText = event.text
            ?.joinToString("")
            ?: ""

        val from = event.fromIndex
        val to = event.toIndex

        val source = event.source

        var selected: String? = null

        if (source != null) {
            val sourceText = source.text?.toString()
            val start = source.textSelectionStart
            val end = source.textSelectionEnd

            if (
                !sourceText.isNullOrEmpty() &&
                start >= 0 &&
                end > start &&
                end <= sourceText.length
            ) {
                selected = sourceText.substring(start, end)

            }
        }


        if (
            selected.isNullOrBlank() &&
            from >= 0 &&
            to > from &&
            eventText.isNotEmpty() &&
            to <= eventText.length
        ) {
            selected = eventText.substring(from, to)

        }

        if (selected.isNullOrBlank() && source != null) {
            val fromNode = extractSelectedText(source)

            if (!fromNode.isNullOrBlank()) {
                selected = fromNode
            }
        }

        if (selected.isNullOrBlank()) {
            return
        }

        lastSelectedText = selected
        lastSelectedPackage = pkg
        lastSelectedAt = System.currentTimeMillis()

        cancelPendingSave()

    }

    private fun extractSelectedText(node: AccessibilityNodeInfo): String? {
        val full = node.text?.toString()
        val selStart = node.textSelectionStart
        val selEnd = node.textSelectionEnd

        if (full != null && selStart >= 0 && selEnd > selStart && selEnd <= full.length) {
            return full.substring(selStart, selEnd)
        }

        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val t = child.text?.toString() ?: continue
            val cs = child.textSelectionStart
            val ce = child.textSelectionEnd
            if (cs >= 0 && ce > cs && ce <= t.length) {
                return t.substring(cs, ce)
            }
        }
        return null
    }

    private fun handleClick(event: AccessibilityEvent) {
        val pkg = event.packageName?.toString()

        val eventText = event.text
            ?.joinToString(" ")
            ?.trim()
            ?: ""

        val description = event.contentDescription
            ?.toString()
            ?.trim()
            ?: ""

        val source = event.source

        val sourceText =
            source?.text?.toString()?.trim() ?: ""

        val sourceDescription =
            source?.contentDescription?.toString()?.trim() ?: ""

        val sourceId =
            source?.viewIdResourceName
                ?.substringAfterLast('/')
                ?.lowercase()

        val isCopy = isCopyLabel(eventText) ||
                isCopyLabel(description) ||
                isCopyLabel(sourceText) ||
                isCopyLabel(sourceDescription) ||
                (sourceId != null && COPY_VIEW_IDS.contains(sourceId))

        if (!isCopy) {
            return
        }

        val selectionText = lastSelectedText
        val selectionPackage = lastSelectedPackage

        val selectionAge =
            if (lastSelectedAt > 0L) {
                System.currentTimeMillis() - lastSelectedAt
            } else {
                Long.MAX_VALUE
            }

        val hasValidSelection =
            !selectionText.isNullOrBlank() &&
                    selectionPackage == pkg &&
                    selectionAge <= SELECTION_TTL_MS

        if (hasValidSelection) {
            schedulePendingSave()
        } else {
            launchClipboardFallbackActivity()

            lastSelectedText = null
            lastSelectedPackage = null
            lastSelectedAt = 0L

            cancelPendingSave()
        }
    }

    private fun launchClipboardFallbackActivity() {
        val options = ActivityOptions.makeCustomAnimation(
            this,
            0,
            0
        ).toBundle()

        scope.launch {
            delay(150)

            withContext(Dispatchers.Main) {
                val intent = Intent(
                    this@ClipboardAccessibilityService,
                    SaveClipboardActivity::class.java
                ).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION)
                    addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK)
                    addFlags(Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
                    putExtra(
                        SaveClipboardActivity.EXTRA_FROM_ACCESSIBILITY,
                        true
                    )
                }

                try {
                    startActivity(intent, options)

                } catch (e: Exception) {
                    Log.e(
                        TAG,
                        "FALLBACK: failed to start Activity",
                        e
                    )
                }
            }
        }
    }

    private fun findSelectedNode(node: AccessibilityNodeInfo?,
                                 depth: Int = 0): AccessibilityNodeInfo? {

        if (node == null) return null
        if (depth > 15) return null

        try {

            val text = node.text
            val start = node.textSelectionStart
            val end = node.textSelectionEnd

            if (
                !text.isNullOrBlank() &&
                start >= 0 &&
                end > start &&
                end <= text.length
            ) {

                return AccessibilityNodeInfo.obtain(node)
            }

            for (i in 0 until node.childCount) {

                val child = node.getChild(i) ?: continue

                try {

                    val result = findSelectedNode(
                        node = child,
                        depth = depth + 1
                    )

                    if (result != null) {
                        return result
                    }

                } finally {
                    child.recycle()
                }
            }

        } catch (e: Exception) {

            Log.e(
                TAG,
                "findSelectedNode error",
                e
            )
        }

        return null
    }

    private fun searchSelection(node: AccessibilityNodeInfo?, depth: Int): String? {
        if (node == null || depth > 8) return null

        val text = node.text?.toString()
        val s = node.textSelectionStart
        val e = node.textSelectionEnd
        if (text != null && s >= 0 && e > s && e <= text.length) {
            return text.substring(s, e)
        }

        for (i in 0 until node.childCount) {
            searchSelection(node.getChild(i), depth + 1)?.let { return it }
        }
        return null
    }

    private fun schedulePendingSave() {
        cancelPendingSave()
        val r = Runnable {
            pendingSave = null
            persistLastSelection()
        }
        pendingSave = r
        handler.postDelayed(r, SAVE_DELAY_MS)
    }

    private fun cancelPendingSave() {
        pendingSave?.let { handler.removeCallbacks(it) }
        pendingSave = null
    }

    private fun persistLastSelection() {
        val text = lastSelectedText ?: run {
            return
        }

        if (text.isBlank()) return

        val age = System.currentTimeMillis() - lastSelectedAt

        if (age > SELECTION_TTL_MS) {
            return
        }

        scope.launch {
            try {
                if (!isMonitoringEnabled()) return@launch

                if (isClipboardSensitive()) return@launch

                repository.insertItem(
                    ClipboardItem(
                        text = text,
                        timestamp = System.currentTimeMillis()
                    )
                )

                withContext(Dispatchers.Main) {
                    Toast.makeText(
                        this@ClipboardAccessibilityService,
                        getString(R.string.clipboard_saved_text),
                        Toast.LENGTH_SHORT
                    ).show()
                }

            } catch (e: Exception) {
                Log.e(TAG, "save failed", e)
            }
        }
    }

    private fun isCopyLabel(text: String): Boolean {
        if (text.isBlank()) return false
        val normalized = text.trim().lowercase()

        if (normalized == copyLabel || normalized == cutLabel) return true

        return COPY_LABELS.any { label ->
            normalized == label.lowercase()
        }
    }

    private suspend fun isMonitoringEnabled(): Boolean {
        return try {
            SettingsDataStore(applicationContext)
                .monitoringEnabledFlow
                .first()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to check monitoring state", e)
            false
        }
    }

    private fun isRealApp(packageName: String): Boolean {
        val hasLaunchIntent = packageManager.getLaunchIntentForPackage(packageName) != null

        val isSystemApp = try {
            val appInfo = packageManager.getApplicationInfo(packageName, 0)
            (appInfo.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0
        } catch (e: PackageManager.NameNotFoundException) {
            false
        }

        val isExcluded = packageName in excludedPackagesSet

        return hasLaunchIntent || !isSystemApp || isExcluded
    }

    private fun isClipboardSensitive(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return false
        }

        return try {
            val clipboardManager = getSystemService(Context.CLIPBOARD_SERVICE)
                    as android.content.ClipboardManager
            val description = clipboardManager.primaryClipDescription

            description?.extras?.getBoolean(
                ClipDescription.EXTRA_IS_SENSITIVE,
                false
            ) ?: false
        } catch (e: Exception) {
            Log.e(TAG, "Failed to check clipboard sensitivity", e)
            false
        }
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        cancelPendingSave()
        pendingReplacements.values.forEach { handler.removeCallbacks(it) }
        pendingReplacements.clear()
        handler.removeCallbacksAndMessages(null)

        quickPasteHandler.removeCallbacksAndMessages(null)

        quickPasteJob?.cancel()
        quickPasteOverlay?.dispose()
        quickPasteOverlay = null

        scope.cancel()
        super.onDestroy()
    }
}
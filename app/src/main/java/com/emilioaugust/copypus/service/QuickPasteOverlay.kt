package com.emilioaugust.copypus.service

import android.accessibilityservice.AccessibilityService
import android.graphics.PixelFormat
import android.graphics.Rect
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.stringResource
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.emilioaugust.copypus.R
import com.emilioaugust.copypus.data.entity.ClipboardItem
import android.os.Handler
import android.os.Looper
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme

class QuickPasteOverlay(
    private val service: AccessibilityService,
    private val onItemSelected: (ClipboardItem) -> Unit,
    private val onDismiss: () -> Unit
) {
    private val windowManager = service.getSystemService(WindowManager::class.java) as WindowManager
    private val lifecycleOwner = OverlayLifecycleOwner()

    private val itemsState = mutableStateOf<List<ClipboardItem>>(emptyList())
    private val isVisible = mutableStateOf(false)

    private var composeView: ComposeView? = null
    private var isAttached = false

    private val handler = Handler(Looper.getMainLooper())

    private var lastAnchorBounds: Rect? = null
    private var isManuallyPositioned = false
    private var currentX = 0
    private var currentY = 0

    private val removeViewRunnable = Runnable {
        if (!isVisible.value) {
            disposeView()
        }
    }

    private val layoutParams: WindowManager.LayoutParams
        get() {
            val density = service.resources.displayMetrics.density
            val width = (240 * density).toInt()
            return WindowManager.LayoutParams(
                width,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = 0
                y = 0
            }
        }

    fun show(items: List<ClipboardItem>, anchorBounds: Rect) {
        if (items.isEmpty()) {
            hide()
            return
        }

        itemsState.value = items
        lastAnchorBounds = Rect(anchorBounds)

        handler.removeCallbacks(removeViewRunnable)
        isVisible.value = true

        if (composeView == null) {
            createView()
        }

        val view = composeView ?: return

        if (!isAttached) {
            try {
                windowManager.addView(view, layoutParams)
                isAttached = true
                lifecycleOwner.start()

                view.addOnLayoutChangeListener(
                    object : View.OnLayoutChangeListener {
                        override fun onLayoutChange(
                            v: View, left: Int, top: Int, right: Int, bottom: Int,
                            oldLeft: Int, oldTop: Int, oldRight: Int, oldBottom: Int
                        ) {
                            if (v.height > 0) {
                                v.removeOnLayoutChangeListener(this)
                                lastAnchorBounds?.let { positionPanel(it) }
                            }
                        }
                    }
                )
            } catch (_: Exception) {
                disposeView()
                return
            }
        } else {
            positionPanel(anchorBounds)
        }
    }

    fun update(items: List<ClipboardItem>) {
        if (items.isEmpty()) {
            hide()
            return
        }

        itemsState.value = items

        if (composeView == null && lastAnchorBounds != null) {
            show(items, lastAnchorBounds!!)
            return
        }

        val view = composeView ?: return
        view.post {
            lastAnchorBounds?.let { positionPanel(it) }
        }
    }

    fun hide() {
        handler.removeCallbacks(removeViewRunnable)
        if (!isAttached) return

        isVisible.value = false
        handler.postDelayed(removeViewRunnable, 250L)
    }

    fun dispose() {
        handler.removeCallbacks(removeViewRunnable)
        isVisible.value = false
        disposeView()
    }

    private fun createView() {
        val view = ComposeView(service).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setViewTreeLifecycleOwner(lifecycleOwner)
            setViewTreeSavedStateRegistryOwner(lifecycleOwner)
            setContent {
                val darkTheme = isSystemInDarkTheme()

                MaterialTheme(
                    colorScheme = if (darkTheme)
                        darkColorScheme(
                            surface = Color.Black,
                            onSurface = Color.White,
                            outlineVariant = Color.LightGray
                        ) else
                        lightColorScheme(
                            surface = Color.White,
                            onSurface = Color.Black,
                            outlineVariant = Color.LightGray
                        )
                ) {
                    AnimatedVisibility(
                        visible = isVisible.value,
                        enter = fadeIn(animationSpec = tween(180))
                                + slideInVertically(animationSpec = tween(220),
                            initialOffsetY = { it / 3 }),
                        exit = fadeOut(animationSpec = tween(180))
                                + slideOutVertically(animationSpec = tween(180),
                            targetOffsetY = { it / 3 })
                    ) {
                        QuickPasteContent(
                            items = itemsState.value,
                            onItemClick = onItemSelected,
                            onDragStart = { isManuallyPositioned = true },
                            onDrag = { dx, dy -> movePanel(dx, dy) },
                            onDragEnd = { isManuallyPositioned = true },
                            onClose = {
                                onDismiss()
                                hide()
                            }
                        )
                    }
                }
            }
        }
        composeView = view
    }

    private fun positionPanel(anchorBounds: Rect) {
        if (isManuallyPositioned) return
        val view = composeView ?: return
        if (!isAttached || view.height <= 0) return

        val density = service.resources.displayMetrics.density
        val screenWidth = service.resources.displayMetrics.widthPixels
        val screenHeight = service.resources.displayMetrics.heightPixels

        val margin = (8 * density).toInt()
        val gap = (10 * density).toInt()
        val additionalOffset = (16 * density).toInt()

        val panelHeight = view.height
        val panelWidth = view.width

        val params = view.layoutParams as WindowManager.LayoutParams
        params.x = ((screenWidth - panelWidth) / 2).coerceAtLeast(margin)

        val spaceAbove = anchorBounds.top
        val spaceBelow = screenHeight - anchorBounds.bottom

        val positionY = when {
            spaceAbove >= panelHeight + gap + additionalOffset -> {
                anchorBounds.top - panelHeight - gap - additionalOffset
            }
            spaceBelow >= panelHeight + gap -> {
                anchorBounds.bottom + gap
            }
            else -> {
                hide()
                return
            }
        }

        if (positionY < margin) {
            hide()
            return
        }

        params.y = positionY
        currentX = params.x
        currentY = params.y

        try {
            windowManager.updateViewLayout(view, params)
        } catch (_: Exception) {
            hide()
        }
    }

    private fun disposeView() {
        val view = composeView ?: return
        if (isAttached) {
            try {
                windowManager.removeView(view)
            } catch (_: Exception) {
            }
        }
        isAttached = false
        composeView = null
    }

    private fun movePanel(dx: Float, dy: Float) {
        val view = composeView ?: return
        if (!isAttached) return

        val params = view.layoutParams as WindowManager.LayoutParams
        val screenWidth = service.resources.displayMetrics.widthPixels
        val screenHeight = service.resources.displayMetrics.heightPixels

        val maxX = (screenWidth - view.width).coerceAtLeast(0)
        val maxY = (screenHeight - view.height).coerceAtLeast(0)

        currentX = (params.x + dx.toInt()).coerceIn(0, maxX)
        currentY = (params.y + dy.toInt()).coerceIn(0, maxY)

        params.x = currentX
        params.y = currentY

        try {
            windowManager.updateViewLayout(view, params)
        } catch (_: Exception) {
        }
    }
}

@Composable
private fun QuickPasteContent(
    items: List<ClipboardItem>,
    onItemClick: (ClipboardItem) -> Unit,
    onDragStart: () -> Unit,
    onDrag: (Float, Float) -> Unit,
    onDragEnd: () -> Unit,
    onClose: () -> Unit
) {
    Surface(
        modifier = Modifier
            .widthIn(max = 290.dp)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant,
                MaterialTheme.shapes.large),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column(modifier = Modifier
            .clip(MaterialTheme.shapes.large)
            .padding(vertical = 4.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .pointerInput(Unit) {
                        detectDragGestures(
                            onDragStart = { onDragStart() },
                            onDragEnd = { onDragEnd() },
                            onDragCancel = { onDragEnd() },
                            onDrag = { change, dragAmount ->
                                change.consume()
                                onDrag(dragAmount.x, dragAmount.y)
                            }
                        )
                    }
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(text = stringResource(R.string.quick_paste), color = MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(text = "⠿", color = MaterialTheme.colorScheme.onSurface)
                    Spacer(Modifier.width(8.dp))
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close",
                        modifier = Modifier
                            .size(18.dp)
                            .clickable { onClose() },
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            LazyColumn(modifier = Modifier.heightIn(max = 140.dp)) {
                items(items = items, key = { it.id }) { item ->
                    Text(
                        text = item.text.orEmpty(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onItemClick(item) }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (item != items.lastOrNull()) {
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 10.dp),
                            thickness = 0.7.dp,
                            color = MaterialTheme.colorScheme.outlineVariant
                        )
                    }
                }
            }
        }
    }
}

private class OverlayLifecycleOwner : LifecycleOwner, SavedStateRegistryOwner {
    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateController = SavedStateRegistryController.create(this)

    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val savedStateRegistry: SavedStateRegistry get() = savedStateController.savedStateRegistry

    init {
        savedStateController.performAttach()
        savedStateController.performRestore(null)
    }

    fun start() { lifecycleRegistry.currentState = Lifecycle.State.RESUMED }
    fun stop() { lifecycleRegistry.currentState = Lifecycle.State.CREATED }
    fun destroy() { lifecycleRegistry.currentState = Lifecycle.State.DESTROYED }
}
package com.emilioaugust.copypus.ui.screens

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.HideSource
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import coil3.compose.rememberAsyncImagePainter
import com.emilioaugust.copypus.ClipboardManagerHelper
import com.emilioaugust.copypus.R
import com.emilioaugust.copypus.data.entity.ClipboardItem
import com.emilioaugust.copypus.data.viewmodel.MainViewModel
import com.emilioaugust.copypus.data.viewmodel.SettingsViewModel
import com.emilioaugust.copypus.ui.EditSheet
import com.emilioaugust.copypus.ui.dialogs.AlertDialogForHide
import com.emilioaugust.copypus.ui.dialogs.PasswordInputDialog
import com.emilioaugust.copypus.ui.dialogs.SetPasswordDialog
import com.emilioaugust.copypus.utils.ClipboardType
import com.emilioaugust.copypus.utils.detectClipboardType
import com.emilioaugust.copypus.utils.formatSectionTitle
import com.emilioaugust.copypus.utils.formatTime
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HiddenScreen(
    viewModel: MainViewModel,
    settingsViewModel: SettingsViewModel,
    onBack: () -> Unit
) {
    val hiddenItems by viewModel.hiddenItems.collectAsState()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    var searchQuery by rememberSaveable { mutableStateOf("") }
    val filteredItems = hiddenItems.filter { item ->
        item.type == "IMAGE" ||
                item.text?.contains(
                    searchQuery,
                    ignoreCase = true
                ) == true
    }
    var editingItem by remember { mutableStateOf<ClipboardItem?>(null) }

    var openAlertDialog by remember { mutableStateOf(false) }
    var bookmarkToHide by remember { mutableStateOf<ClipboardItem?>(null) }

    val groupedItems = filteredItems.groupBy { formatSectionTitle(it.timestamp, context) }
    val scope = rememberCoroutineScope()
    val clipboardHelper = remember { ClipboardManagerHelper(context.applicationContext) }

    var showPasswordDialog by remember { mutableStateOf(false) }
    var showSetPasswordDialog by remember { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }
    var isPasswordCorrect by remember { mutableStateOf(false) }
    var isPasswordSet by remember { mutableStateOf(false) }
    var passwordError by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        isPasswordSet = settingsViewModel.isPasswordSet().first()

        if (!isPasswordSet) {
            isPasswordCorrect = true
        } else {
            showPasswordDialog = true
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState, modifier = Modifier.padding(0.dp)) {
                data -> CustomSnackBar(data)
        }},
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text(stringResource(R.string.hidden_items, hiddenItems.count()), color = MaterialTheme.colorScheme.tertiary, fontWeight = FontWeight.Bold) },
                actions = {
                    if (isPasswordCorrect) {
                        Box {
                            IconButton(onClick = { showMenu = true }) {
                                Icon(Icons.Default.MoreVert, contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer)
                            }

                            DropdownMenu(
                                expanded = showMenu,
                                onDismissRequest = { showMenu = false },
                                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                shape = MaterialTheme.shapes.small,
                                shadowElevation = 8.dp,
                                tonalElevation = 8.dp
                            ) {
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            if (isPasswordSet) {
                                                stringResource(R.string.change_password)
                                            } else {
                                                stringResource(R.string.set_password)
                                            }
                                        )
                                    },
                                    onClick = {
                                        showMenu = false
                                        showSetPasswordDialog = true
                                    },
                                    leadingIcon = {
                                        Icon(Icons.Default.Lock, contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onTertiary)
                                    }
                                )

                                if (isPasswordSet) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.remove_password)) },
                                        onClick = {
                                            showMenu = false
                                            settingsViewModel.removePassword()
                                            isPasswordSet = false
                                            Toast.makeText(
                                                context,
                                                context.getString(R.string.password_removed),
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        },
                                        leadingIcon = {
                                            Icon(Icons.Default.LockOpen,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onTertiary)
                                        }
                                    )
                                }

                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.unhide_all)) },
                                    onClick = {
                                        showMenu = false
                                        viewModel.unhideAll()
                                        Toast.makeText(
                                            context,
                                            context.getString(R.string.all_items_unhidden),
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    },
                                    leadingIcon = {
                                        Icon(Icons.Default.Visibility,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onTertiary)
                                    }
                                )
                            }
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = { onBack() }) {
                        Icon(
                            Icons.Default.ArrowBack,
                            contentDescription = null
                        )
                    }
                },
                windowInsets = WindowInsets(0, 0, 0, 0)
            )
        },
    ) { paddingValues ->
        if (isPasswordCorrect) {
            if (hiddenItems.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(paddingValues),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.empty_history),
                        style = MaterialTheme.typography.bodyLarge,
                        color = Color.LightGray,
                        textAlign = TextAlign.Center
                    )
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(
                            top = paddingValues.calculateTopPadding(),
                            start = paddingValues.calculateStartPadding(LayoutDirection.Ltr),
                            end = paddingValues.calculateEndPadding(LayoutDirection.Ltr),
                            bottom = 0.dp
                        )
                ) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = {
                            searchQuery = it
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(
                                horizontal = 16.dp
                            ),
                        placeholder = {
                            Text(stringResource(R.string.search_title))
                        },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = MaterialTheme.colorScheme.tertiary,
                            unfocusedTextColor = MaterialTheme.colorScheme.tertiary,
                            cursorColor = MaterialTheme.colorScheme.tertiary,
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                            focusedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            unfocusedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            unfocusedPlaceholderColor = Color.Gray
                        ),
                        singleLine = true,
                        leadingIcon = {
                            Icon(
                                Icons.Default.Search,
                                contentDescription = null,
                                tint = Color.Gray
                            )
                        },
                        shape = MaterialTheme.shapes.medium
                    )

                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        groupedItems.forEach { (sectionTitle, sectionItems) ->
                            item {
                                Text(
                                    text = sectionTitle,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.Gray,
                                    modifier = Modifier.padding(
                                        vertical = 8.dp
                                    )
                                )
                            }

                            items(
                                items = sectionItems,
                                key = { it.id }
                            ) { item ->
                                AnimatedVisibility(
                                    visible = true,
                                    enter = fadeIn() + expandVertically(),
                                    exit = fadeOut() + shrinkVertically()
                                ) {
                                    HiddenItemCard(
                                        item = item,
                                        onCopy = {
                                            clipboardHelper.copyTextToClipboard(
                                                item.text
                                            )
                                            Toast.makeText(
                                                context,
                                                context.getString(R.string.text_copied_text),
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        },
                                        onDelete = {
                                            viewModel.deleteItem(item)
                                            scope.launch {
                                                val result = snackbarHostState.showSnackbar(
                                                    message = context.getString(R.string.clipboard_deleted_text),
                                                    actionLabel = context.getString(R.string.undo_text),
                                                    duration = SnackbarDuration.Short
                                                )

                                                if (result == SnackbarResult.ActionPerformed) {
                                                    viewModel.restoreItem(item)
                                                }
                                            }
                                        },
                                        onLongClick = {
                                            if (item.type == "TEXT") {
                                                editingItem = item
                                            }
                                        },
                                        onHide = {
                                            openAlertDialog = true
                                            bookmarkToHide = item
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator()
            }
        }
    }
    if (showPasswordDialog) {
        PasswordInputDialog(
            onDismiss = {
                showPasswordDialog = false
                onBack()
            },
            onPasswordEntered = { password ->
                scope.launch {
                    val isValid = settingsViewModel.verifyPassword(password)
                    if (isValid) {
                        isPasswordCorrect = true
                        showPasswordDialog = false
                        passwordError = false
                    } else {
                        passwordError = true
                    }
                }
            },
            isError = passwordError
        )
    }

    if (showSetPasswordDialog) {
        SetPasswordDialog(
            onDismiss = { showSetPasswordDialog = false },
            onPasswordSet = { password ->
                settingsViewModel.setPassword(password)
                isPasswordSet = true
                showSetPasswordDialog = false
                Toast.makeText(
                    context,
                    context.getString(R.string.password_set_successfully),
                    Toast.LENGTH_SHORT
                ).show()
            }
        )
    }

    if(openAlertDialog) {
        AlertDialogForHide(
            onDismissRequest = { openAlertDialog = false },
            onConfirmation = {
                viewModel.toggleHidden(bookmarkToHide!!)
                openAlertDialog = false
                Toast.makeText(
                    context,
                    context.getString(R.string.copied_item_hidden),
                    Toast.LENGTH_SHORT
                ).show()
            },
            dialogTitle = stringResource(R.string.are_you_sure),
            dialogText = stringResource(R.string.do_you_really_want_to_unhide_this),
            icon = Icons.Default.HideSource,
            yesBtn = stringResource(R.string.yes_unhide)
        )
    }

    editingItem?.let { item ->
        if (item.type == "TEXT" && item.text != null) {
            ModalBottomSheet(
                onDismissRequest = {
                    editingItem = null
                },
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
            ) {
                EditSheet(
                    initialText = item.text,
                    onDismiss = {
                        editingItem = null
                    },
                    onSave = { newText ->
                        viewModel.updateItem(
                            item.copy(text = newText)
                        )
                        editingItem = null
                    }
                )
            }
        }
    }
}

@Composable
fun HiddenItemCard(item: ClipboardItem, onCopy: () -> Unit,
                      onDelete: () -> Unit, onLongClick: () -> Unit, onHide: () -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    var showImageViewer by remember { mutableStateOf(false) }
    val dismissState = rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            when(value) {
                SwipeToDismissBoxValue.EndToStart -> {
                    onDelete()
                    true
                }
                else -> false
            }
        }
    )
    val type = if (item.type == "IMAGE") {
        ClipboardType.IMAGE
    } else {
        detectClipboardType(item.text ?: "")
    }

    SwipeToDismissBox(
        state = dismissState,
        enableDismissFromStartToEnd = true,
        enableDismissFromEndToStart = true,
        backgroundContent = {
            val direction = dismissState.dismissDirection
            val color by animateColorAsState(
                when(direction) {
                    SwipeToDismissBoxValue.EndToStart -> Color(0xFFE57373)
                    else -> MaterialTheme.colorScheme.surface
                },
                label = ""
            )

            val icon = when(direction) {
                SwipeToDismissBoxValue.EndToStart -> Icons.Default.Delete
                else -> Icons.Default.Delete
            }
            val alignment = when(direction) {
                SwipeToDismissBoxValue.EndToStart -> Alignment.CenterEnd
                else -> Alignment.CenterEnd
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(MaterialTheme.shapes.medium)
                    .background(color)
                    .padding(horizontal = 20.dp),
                contentAlignment = alignment
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = Color.White
                )
            }
        }
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .border(
                    width = 0.8.dp,
                    color = MaterialTheme.colorScheme.outline,
                    shape = MaterialTheme.shapes.medium
                )
                .clip(MaterialTheme.shapes.medium),
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                if (item.type == "IMAGE" && item.imagePath != null) {
                    Image(
                        painter = rememberAsyncImagePainter(item.imagePath),
                        contentDescription = item.text,
                        modifier = Modifier
                            .size(64.dp)
                            .clip(MaterialTheme.shapes.small)
                            .combinedClickable(
                                onClick = { showImageViewer = true },
                                onLongClick = onHide
                            ),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .clip(MaterialTheme.shapes.small)
                            .background(MaterialTheme.colorScheme.secondaryContainer)
                            .combinedClickable(
                                onClick = onHide,
                                onLongClick = onLongClick
                            )
                    ) {
                        Icon(
                            imageVector = when (type) {
                                ClipboardType.LINK ->
                                    Icons.Default.Link

                                ClipboardType.CODE ->
                                    Icons.Default.Code

                                ClipboardType.TEXT ->
                                    Icons.Default.TextFields

                                ClipboardType.IMAGE ->
                                    Icons.Default.Image
                            },
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onTertiary,
                            modifier = Modifier
                                .padding(16.dp)
                                .size(24.dp)
                        )
                    }
                }

                Spacer(
                    modifier = Modifier.width(6.dp)
                )

                Column(modifier = Modifier
                    .weight(1f)
                    .padding(start = 8.dp)
                    .animateContentSize(
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioNoBouncy,
                            stiffness = Spring.StiffnessMedium
                        )
                    ),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    if (item.type == "TEXT") {
                        SelectionContainer {
                            item.text?.let {
                                Text(
                                    text = it,
                                    maxLines = if (expanded) Int.MAX_VALUE else 2,
                                    overflow = if (expanded)
                                        TextOverflow.Visible
                                    else
                                        TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                            }
                        }
                    } else if (item.type == "IMAGE") {
                        item.text?.let {
                            Text(
                                text = it,
                                maxLines = if (expanded) Int.MAX_VALUE else 2,
                                overflow = if (expanded)
                                    TextOverflow.Visible
                                else
                                    TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.combinedClickable(
                                    onClick = {},
                                    onLongClick = onLongClick
                                )
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(4.dp))

                    Text(
                        text = formatTime(item.timestamp),
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.Gray,
                    )
                }
                Spacer(Modifier.width(10.dp))

                Icon(
                    Icons.Default.ContentCopy,
                    contentDescription = null,
                    modifier = Modifier
                        .padding(top = 12.dp)
                        .size(24.dp)
                        .clickable { onCopy() }
                )
                Spacer(Modifier.width(14.dp))
                Icon(
                    imageVector =
                        if (expanded)
                            Icons.Default.ExpandLess
                        else
                            Icons.Default.ExpandMore,
                    contentDescription = null,
                    modifier = Modifier
                        .padding(top = 12.dp)
                        .clickable { expanded = !expanded }
                )
            }
        }
    }

    if (showImageViewer && item.imagePath != null) {
        ImageViewerDialog(
            imagePath = item.imagePath,
            onDismiss = {
                showImageViewer = false
            }
        )
    }
}
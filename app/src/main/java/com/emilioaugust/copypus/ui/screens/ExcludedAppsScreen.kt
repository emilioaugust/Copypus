package com.emilioaugust.copypus.ui.screens

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.filled.Deselect
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import com.emilioaugust.copypus.R
import com.emilioaugust.copypus.data.enums.AppInfo
import com.emilioaugust.copypus.data.viewmodel.SettingsViewModel
import com.emilioaugust.copypus.ui.theme.lighten

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExcludedAppsScreen(settingsViewModel: SettingsViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val apps by settingsViewModel.apps.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }

    val allExcluded = apps.isNotEmpty() && apps.all { it.isExcluded }
    val allPackageNames = apps.map { it.packageName }.toSet()

    val excludedApps = apps.filter { it.isExcluded }
    val nonExcludedApps = apps.filter { !it.isExcluded }

    Scaffold(
        snackbarHost = {
            SnackbarHost(snackbarHostState, modifier = Modifier.padding(0.dp)) { data ->
                CustomSnackBar(data)
            }
        },
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        stringResource(R.string.excluded_apps),
                        color = MaterialTheme.colorScheme.tertiary,
                        fontWeight = FontWeight.Bold
                    )
                },
                actions = {
                    ClipboardTopBarMenu(
                        text = if (allExcluded) stringResource(R.string.deselect_all)
                        else stringResource(R.string.select_all),
                        icon = if (allExcluded) Icons.Default.Deselect
                        else Icons.Default.SelectAll,
                        onDropdownClick = {
                            settingsViewModel.toggleAllExclusions(allPackageNames)
                            val message = if (allExcluded) {
                                context.getString(R.string.all_apps_unexcluded)
                            } else {
                                context.getString(R.string.all_apps_excluded)
                            }
                            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                        }
                    )
                },
                navigationIcon = {
                    IconButton(onClick = { onBack() }) {
                        Icon(Icons.Default.ArrowBack, contentDescription = null)
                    }
                },
                windowInsets = WindowInsets(0, 0, 0, 0)
            )
        },
    ) { paddingValues ->
        if (apps.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize().padding(paddingValues),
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
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(paddingValues),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (excludedApps.isNotEmpty()) {
                    items(excludedApps, key = { it.packageName }) { app ->
                        AppItemRow(
                            appInfo = app,
                            checked = app.isExcluded,
                            onCheckedChange = { isChecked ->
                                settingsViewModel.toggleExclusion(app.packageName, isChecked)
                            }
                        )
                    }

                    item {
                        HorizontalDivider(
                            modifier = Modifier.padding(vertical = 8.dp),
                            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)
                        )
                    }
                }

                items(nonExcludedApps, key = { it.packageName }) { app ->
                    AppItemRow(
                        appInfo = app,
                        checked = app.isExcluded,
                        onCheckedChange = { isChecked ->
                            settingsViewModel.toggleExclusion(app.packageName, isChecked)
                        }
                    )
                }
            }
        }
    }
}

@Composable
fun AppItemRow(appInfo: AppInfo, checked: Boolean,
                         onCheckedChange: (Boolean) -> Unit) {
    val imageBitmap = remember(appInfo.icon) {
        appInfo.icon.toBitmap().asImageBitmap()
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            bitmap = imageBitmap,
            modifier = Modifier.size(40.dp),
            contentDescription = null,
            tint = Color.Unspecified
        )

        Spacer(Modifier.width(12.dp))

        Column(
            modifier = Modifier.weight(1f)
        ) {
            Text(
                appInfo.appName,
                style = MaterialTheme.typography.bodyLarge
            )

            Text(
                appInfo.packageName,
                style = MaterialTheme.typography.bodySmall,
                color = Color.Gray
            )
        }

        Switch(
            checked = appInfo.isExcluded,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedTrackColor = MaterialTheme.colorScheme.primary.lighten(0.8f),
                checkedThumbColor = MaterialTheme.colorScheme.primary,
                uncheckedTrackColor = Color.LightGray,
                uncheckedThumbColor = Color.Gray
            )
        )
    }
}
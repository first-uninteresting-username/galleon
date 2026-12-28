package io.github.first_uninteresting_username.galleon.ui

import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import android.provider.Settings
import android.text.format.Formatter
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItem
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.first_uninteresting_username.galleon.R
import io.github.first_uninteresting_username.galleon.SettingsViewModel
import io.github.first_uninteresting_username.galleon.edit.KeptOriginals

private const val SOURCE_CODE = "https://github.com/first-uninteresting-username/galleon"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit, viewModel: SettingsViewModel = viewModel()) {
    val context = LocalContext.current
    var canManageMedia by remember { mutableStateOf(MediaStore.canManageMedia(context)) }
    LifecycleResumeEffect(Unit) {
        canManageMedia = MediaStore.canManageMedia(context)
        viewModel.refresh()
        onPauseOrDispose {}
    }
    val originals by viewModel.originals.collectAsStateWithLifecycle()
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings)) },
                navigationIcon = {
                    ActionButton(R.drawable.ic_back, R.string.back, onClick = onBack)
                },
            )
        },
    ) { padding ->
        Box(
            Modifier
                .padding(padding)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            contentAlignment = Alignment.TopCenter,
        ) {
            // Lines that span a whole tablet are hard to read.
            Column(Modifier.widthIn(max = 640.dp)) {
                SettingsItem(
                    title = stringResource(R.string.manage_media_title),
                    description = stringResource(
                        if (canManageMedia) R.string.manage_media_on else R.string.manage_media_off,
                    ),
                ) {
                    context.startActivity(
                        Intent(
                            Settings.ACTION_REQUEST_MANAGE_MEDIA,
                            Uri.fromParts("package", context.packageName, null),
                        ),
                    )
                }
                OriginalsItem(originals, viewModel::deleteOriginals)
                SettingsItem(
                    title = stringResource(R.string.missing_photos_title),
                    description = stringResource(R.string.missing_photos_message),
                ) { openAppSettings(context) }
                AboutItem()
            }
        }
    }
}

@Composable
private fun OriginalsItem(originals: KeptOriginals?, onDelete: (onlyUnused: Boolean) -> Unit) {
    var showDialog by rememberSaveable { mutableStateOf(false) }
    SettingsItem(
        title = stringResource(R.string.originals_title),
        description = when {
            // The same height as the text that follows.
            originals == null -> "\n"
            originals.count == 0 -> stringResource(R.string.originals_none)
            else -> pluralStringResource(
                R.plurals.originals_kept,
                originals.count,
                originals.count,
                sizeLabel(originals.bytes),
            )
        },
        enabled = originals != null && originals.count > 0,
    ) { showDialog = true }
    if (showDialog && originals != null) {
        DeleteOriginalsDialog(
            originals = originals,
            onDelete = {
                showDialog = false
                onDelete(it)
            },
            onDismiss = { showDialog = false },
        )
    }
}

@Composable
private fun DeleteOriginalsDialog(
    originals: KeptOriginals,
    onDelete: (onlyUnused: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val hasChoice = originals.unusedCount in 1..<originals.count
    var onlyUnused by rememberSaveable { mutableStateOf(hasChoice) }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = { onDelete(hasChoice && onlyUnused) }) {
                Text(stringResource(R.string.originals_delete))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
        title = { Text(stringResource(R.string.originals_delete_title)) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(stringResource(R.string.originals_delete_message))
                if (hasChoice) {
                    Column(Modifier.selectableGroup()) {
                        Choice(
                            text = pluralStringResource(
                                R.plurals.originals_unused,
                                originals.unusedCount,
                                originals.unusedCount,
                                sizeLabel(originals.unusedBytes),
                            ),
                            isSelected = onlyUnused,
                        ) { onlyUnused = true }
                        Choice(
                            text = pluralStringResource(
                                R.plurals.originals_all,
                                originals.count,
                                originals.count,
                                sizeLabel(originals.bytes),
                            ),
                            isSelected = !onlyUnused,
                        ) { onlyUnused = false }
                    }
                }
                if (originals.unusedCount > 0) {
                    Text(stringResource(R.string.originals_unused_hint))
                }
            }
        },
    )
}

@Composable
private fun Choice(text: String, isSelected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .selectable(isSelected, role = Role.RadioButton, onClick = onClick),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = isSelected, onClick = null)
        Text(text)
    }
}

@Composable
private fun AboutItem() {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val version = remember {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
    }
    SettingsItem(
        title = stringResource(R.string.about_title, version),
        description = stringResource(R.string.about_message),
    ) {
        try {
            uriHandler.openUri(SOURCE_CODE)
        } catch (_: IllegalArgumentException) {
            // There is no browser.
        }
    }
}

@Composable
private fun sizeLabel(bytes: Long) = Formatter.formatShortFileSize(LocalContext.current, bytes)

@Composable
private fun SettingsItem(
    title: String,
    description: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    ListItem(
        headlineContent = { Text(title) },
        modifier = Modifier.clickable(enabled = enabled, onClick = onClick),
        supportingContent = { Text(description) },
    )
}

package io.openbox.vpn.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.InstallMobile
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import io.openbox.vpn.BuildConfig
import io.openbox.vpn.core.ByteFormat
import io.openbox.vpn.core.UpdateInfo
import io.openbox.vpn.core.UpdateState
import io.openbox.vpn.data.AppSettings
import io.openbox.vpn.ui.theme.OpenBoxColors

@Composable
fun UpdatesScreen(
    settings: AppSettings,
    updateState: UpdateState,
    onBack: () -> Unit,
    onToggleAutoUpdate: (Boolean) -> Unit,
    onCheckNow: () -> Unit,
    onDownload: (UpdateInfo) -> Unit,
    onCancelDownload: () -> Unit,
    onInstall: (String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(OpenBoxColors.Canvas)
    ) {
        SubScreenHeader(title = "Updates", onBack = onBack)

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
        ) {
            // Current version + live status card
            Column(
                modifier = Modifier
                    .padding(horizontal = 24.dp, vertical = 10.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(OpenBoxColors.Surface)
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    androidx.compose.material3.Icon(
                        Icons.Outlined.SystemUpdate,
                        contentDescription = null,
                        tint = OpenBoxColors.Connected,
                        modifier = Modifier.size(22.dp)
                    )
                    Column {
                        Text(
                            "OpenBox ${BuildConfig.VERSION_NAME}",
                            style = MaterialTheme.typography.titleMedium,
                            color = OpenBoxColors.TextPrimary
                        )
                        Text(
                            "Build ${BuildConfig.VERSION_CODE}",
                            style = MaterialTheme.typography.bodySmall,
                            color = OpenBoxColors.TextSecondary
                        )
                    }
                }

                when (updateState) {
                    UpdateState.Idle -> {
                        Text("Tap Check for updates to look for a new release.", style = MaterialTheme.typography.bodySmall, color = OpenBoxColors.TextSecondary)
                        PrimaryPillButton("Check for updates", onClick = onCheckNow, icon = Icons.Outlined.Refresh)
                    }
                    UpdateState.Checking -> {
                        Text("Checking server for updates…", style = MaterialTheme.typography.bodySmall, color = OpenBoxColors.TextSecondary)
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = OpenBoxColors.Connected, trackColor = OpenBoxColors.SurfaceElevated)
                    }
                    is UpdateState.UpToDate -> {
                        Text("You're up to date.", style = MaterialTheme.typography.bodySmall, color = OpenBoxColors.Connected)
                        PrimaryPillButton("Check for updates", onClick = onCheckNow, icon = Icons.Outlined.Refresh)
                    }
                    is UpdateState.Available -> {
                        val info = updateState.info
                        Text("New version available: v${info.version}", style = MaterialTheme.typography.bodyMedium, color = OpenBoxColors.Connected)
                        if (info.notes.isNotBlank()) {
                            Text(info.notes, style = MaterialTheme.typography.bodySmall, color = OpenBoxColors.TextSecondary)
                        }
                        PrimaryPillButton("Download v${info.version}", onClick = { onDownload(info) }, icon = Icons.Outlined.Download)
                    }
                    is UpdateState.Downloading -> {
                        val pct = updateState.progressFraction?.let { "${(it * 100).toInt()}%" } ?: ""
                        val sizeText = if (updateState.totalBytes > 0L) {
                            "${ByteFormat.bytes(updateState.downloadedBytes)} / ${ByteFormat.bytes(updateState.totalBytes)}"
                        } else {
                            ByteFormat.bytes(updateState.downloadedBytes)
                        }
                        Text("Downloading v${updateState.info.version}… $pct ($sizeText)", style = MaterialTheme.typography.bodySmall, color = OpenBoxColors.TextPrimary)
                        val frac = updateState.progressFraction
                        if (frac != null) {
                            LinearProgressIndicator(progress = { frac }, modifier = Modifier.fillMaxWidth(), color = OpenBoxColors.Connected, trackColor = OpenBoxColors.SurfaceElevated)
                        } else {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = OpenBoxColors.Connected, trackColor = OpenBoxColors.SurfaceElevated)
                        }
                        TextButton(onClick = onCancelDownload) {
                            Text("Cancel download", color = OpenBoxColors.TextSecondary)
                        }
                    }
                    is UpdateState.ReadyToInstall -> {
                        Text("Downloaded v${updateState.info.version}. Ready to install.", style = MaterialTheme.typography.bodySmall, color = OpenBoxColors.Connected)
                        PrimaryPillButton("Install update", onClick = { onInstall(updateState.filePath) }, icon = Icons.Outlined.InstallMobile)
                    }
                    is UpdateState.Error -> {
                        Text(updateState.message, style = MaterialTheme.typography.bodySmall, color = OpenBoxColors.Error)
                        PrimaryPillButton("Retry check", onClick = onCheckNow, icon = Icons.Outlined.Refresh)
                    }
                }
            }

            Spacer(Modifier.height(6.dp))
            CalmHairline()
            Spacer(Modifier.height(6.dp))

            SectionLabel("Preferences")
            CalmSwitchRow(
                title = "Auto update check",
                subtitle = "Automatically notify when a new release is available",
                checked = settings.autoUpdateEnabled,
                onCheckedChange = onToggleAutoUpdate
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
fun UpdateAvailableDialog(
    state: UpdateState,
    onDownload: (UpdateInfo) -> Unit,
    onCancelDownload: () -> Unit,
    onInstall: (String) -> Unit,
    onDismiss: () -> Unit
) {
    when (state) {
        is UpdateState.Available -> {
            val info = state.info
            AlertDialog(
                onDismissRequest = onDismiss,
                containerColor = OpenBoxColors.SurfaceElevated,
                title = { Text("Update available", color = OpenBoxColors.TextPrimary) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "A new version (v${info.version}) is available. Do you want to download it now?",
                            color = OpenBoxColors.TextPrimary,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        if (info.notes.isNotBlank()) {
                            Text(info.notes, color = OpenBoxColors.TextSecondary, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = { onDownload(info) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = OpenBoxColors.Connected,
                            contentColor = OpenBoxColors.Canvas
                        )
                    ) { Text("Download") }
                },
                dismissButton = {
                    TextButton(onClick = onDismiss) {
                        Text("Later", color = OpenBoxColors.TextSecondary)
                    }
                }
            )
        }
        is UpdateState.Downloading -> {
            val pct = state.progressFraction?.let { "${(it * 100).toInt()}%" } ?: ""
            val sizeText = if (state.totalBytes > 0L) {
                "${ByteFormat.bytes(state.downloadedBytes)} / ${ByteFormat.bytes(state.totalBytes)}"
            } else {
                ByteFormat.bytes(state.downloadedBytes)
            }
            AlertDialog(
                onDismissRequest = { /* keep visible or let user hide */ onDismiss() },
                containerColor = OpenBoxColors.SurfaceElevated,
                title = { Text("Downloading v${state.info.version}", color = OpenBoxColors.TextPrimary) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("$pct • $sizeText", color = OpenBoxColors.TextSecondary, style = MaterialTheme.typography.bodySmall)
                        val frac = state.progressFraction
                        if (frac != null) {
                            LinearProgressIndicator(progress = { frac }, modifier = Modifier.fillMaxWidth(), color = OpenBoxColors.Connected, trackColor = OpenBoxColors.Canvas)
                        } else {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = OpenBoxColors.Connected, trackColor = OpenBoxColors.Canvas)
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = onDismiss) {
                        Text("Hide", color = OpenBoxColors.TextPrimary)
                    }
                },
                dismissButton = {
                    TextButton(onClick = onCancelDownload) {
                        Text("Cancel", color = OpenBoxColors.Error)
                    }
                }
            )
        }
        is UpdateState.ReadyToInstall -> {
            AlertDialog(
                onDismissRequest = onDismiss,
                containerColor = OpenBoxColors.SurfaceElevated,
                title = { Text("Ready to install", color = OpenBoxColors.TextPrimary) },
                text = {
                    Text(
                        "OpenBox v${state.info.version} has finished downloading inside the app.",
                        color = OpenBoxColors.TextSecondary,
                        style = MaterialTheme.typography.bodyMedium
                    )
                },
                confirmButton = {
                    Button(
                        onClick = { onInstall(state.filePath) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = OpenBoxColors.Connected,
                            contentColor = OpenBoxColors.Canvas
                        )
                    ) { Text("Install") }
                },
                dismissButton = {
                    TextButton(onClick = onDismiss) {
                        Text("Later", color = OpenBoxColors.TextSecondary)
                    }
                }
            )
        }
        else -> Unit
    }
}

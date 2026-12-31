package io.openbox.vpn.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import io.openbox.vpn.core.SplitTunnelMode
import io.openbox.vpn.data.AppSettings
import io.openbox.vpn.ui.theme.OpenBoxColors

@Composable
fun SplitTunnelScreen(
    apps: List<InstalledAppItem>,
    settings: AppSettings,
    onEnsureLoaded: () -> Unit,
    onBack: () -> Unit,
    onSave: (SplitTunnelMode, Set<String>) -> Unit
) {
    LaunchedEffect(Unit) { onEnsureLoaded() }

    var draftMode by remember(settings.splitTunnelMode) { mutableStateOf(settings.splitTunnelMode) }
    var draftPackages by remember(settings.splitTunnelPackages) { mutableStateOf(settings.splitTunnelPackages) }
    var query by remember { mutableStateOf("") }
    var showSystem by remember { mutableStateOf(false) }

    val filtered = remember(apps, query, showSystem) {
        apps.filter { app ->
            (showSystem || !app.isSystem) && (
                query.isBlank() ||
                    app.label.contains(query, ignoreCase = true) ||
                    app.packageName.contains(query, ignoreCase = true)
                )
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(OpenBoxColors.Canvas)
    ) {
        SubScreenHeader(title = "VPN apps", onBack = onBack)

        Column(modifier = Modifier.weight(1f)) {
            SectionLabel("Route through OpenBox")

            RadioOptionRow(
                title = "All apps",
                subtitle = "OpenBox itself stays outside the VPN.",
                selected = draftMode == SplitTunnelMode.OFF,
                onClick = { draftMode = SplitTunnelMode.OFF }
            )
            RadioOptionRow(
                title = "Only selected apps",
                subtitle = "Other apps use their usual connection.",
                selected = draftMode == SplitTunnelMode.INCLUDE,
                onClick = { draftMode = SplitTunnelMode.INCLUDE }
            )
            RadioOptionRow(
                title = "All except selected apps",
                subtitle = "Selected apps use their usual connection.",
                selected = draftMode == SplitTunnelMode.EXCLUDE,
                onClick = { draftMode = SplitTunnelMode.EXCLUDE }
            )

            if (draftMode != SplitTunnelMode.OFF) {
                Spacer(Modifier.height(6.dp))
                CalmHairline()
                Spacer(Modifier.height(10.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = { Text("Search apps (${draftPackages.size} selected)", color = OpenBoxColors.TextMuted) },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = OpenBoxColors.Connected,
                            unfocusedBorderColor = OpenBoxColors.Hairline,
                            focusedTextColor = OpenBoxColors.TextPrimary,
                            unfocusedTextColor = OpenBoxColors.TextPrimary
                        ),
                        modifier = Modifier.weight(1f)
                    )
                }

                CalmSwitchRow(
                    title = "Show system apps",
                    subtitle = "Include preinstalled Android packages",
                    checked = showSystem,
                    onCheckedChange = { showSystem = it }
                )

                LazyColumn(modifier = Modifier.weight(1f)) {
                    items(filtered, key = { it.packageName }) { item ->
                        val checked = draftPackages.contains(item.packageName)
                        val iconBitmap = remember(item.packageName) {
                            runCatching { item.icon?.toBitmap(96, 96)?.asImageBitmap() }.getOrNull()
                        }
                        val toggle = {
                            draftPackages = if (checked) {
                                draftPackages - item.packageName
                            } else {
                                draftPackages + item.packageName
                            }
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { toggle() }
                                .padding(horizontal = 24.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (iconBitmap != null) {
                                Image(
                                    bitmap = iconBitmap,
                                    contentDescription = item.label,
                                    modifier = Modifier.size(34.dp)
                                )
                            } else {
                                Spacer(Modifier.size(34.dp))
                            }
                            Spacer(Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.label, maxLines = 1, overflow = TextOverflow.Ellipsis, color = OpenBoxColors.TextPrimary)
                                Text(
                                    item.packageName,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = OpenBoxColors.TextMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { toggle() },
                                colors = CheckboxDefaults.colors(
                                    checkedColor = OpenBoxColors.Connected,
                                    checkmarkColor = OpenBoxColors.Canvas,
                                    uncheckedColor = OpenBoxColors.TextMuted
                                )
                            )
                        }
                    }
                }
            } else {
                Spacer(Modifier.weight(1f))
            }
        }

        Column(modifier = Modifier.padding(horizontal = 24.dp, vertical = 18.dp)) {
            PrimaryPillButton(
                text = "Save VPN apps",
                onClick = {
                    onSave(draftMode, draftPackages)
                    onBack()
                }
            )
        }
    }
}

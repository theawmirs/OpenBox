package io.openbox.vpn.ui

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import io.openbox.vpn.ui.theme.OpenBoxColors

@Composable
fun AddProfileScreen(
    onBack: () -> Unit,
    onPasteClipboard: () -> Unit,
    onPickFile: () -> Unit,
    onImportText: (String) -> Unit,
    onOpenSubscriptions: () -> Unit
) {
    var text by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(OpenBoxColors.Canvas)
    ) {
        SubScreenHeader(title = "Add profile", onBack = onBack)

        Column(modifier = Modifier.padding(horizontal = 24.dp)) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Import ovpn://, .ovpn, skirk:, goose://, flow://, DNS tunnels (masterdns://, cottendns://, soar://, dnstt://, noizdns://, vaydns://, slipstream://), or a subscription.",
                style = MaterialTheme.typography.bodyLarge,
                color = OpenBoxColors.TextSecondary
            )

            Spacer(Modifier.height(24.dp))

            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                placeholder = { Text("ovpn://, skirk:, goose://, flow://, soar://, dnstt://…", color = OpenBoxColors.TextMuted) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(112.dp),
                maxLines = 5,
                shape = RoundedCornerShape(10.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = OpenBoxColors.Connected,
                    unfocusedBorderColor = OpenBoxColors.Hairline,
                    focusedTextColor = OpenBoxColors.TextPrimary,
                    unfocusedTextColor = OpenBoxColors.TextPrimary,
                    cursorColor = OpenBoxColors.Connected
                )
            )

            Spacer(Modifier.height(18.dp))

            if (text.isBlank()) {
                PrimaryPillButton(
                    text = "Paste profile",
                    icon = Icons.Outlined.ContentPaste,
                    onClick = onPasteClipboard
                )
            } else {
                PrimaryPillButton(
                    text = "Import profile",
                    onClick = { onImportText(text) }
                )
            }

            Spacer(Modifier.height(20.dp))

            SimpleActionRow(
                icon = Icons.Outlined.FolderOpen,
                label = "Choose profile file (.ovpn / .skirk / .json)",
                onClick = onPickFile
            )
            SimpleActionRow(
                icon = Icons.Outlined.CloudSync,
                label = "Add subscription URL",
                onClick = onOpenSubscriptions
            )
        }
    }
}

@Composable
private fun SimpleActionRow(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = OpenBoxColors.TextPrimary,
            modifier = Modifier.size(21.dp)
        )
        Spacer(Modifier.width(16.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = OpenBoxColors.TextPrimary
        )
    }
}

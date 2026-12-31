package io.openbox.vpn.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import io.openbox.vpn.ui.theme.OpenBoxColors

@Composable
fun LogsScreen(
    logs: List<String>,
    onBack: () -> Unit,
    onCopyAll: (String) -> Unit,
    onClear: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(OpenBoxColors.Canvas)
    ) {
        SubScreenHeader(
            title = "Connection logs",
            onBack = onBack,
            actions = {
                IconButton(onClick = { onCopyAll(logs.joinToString("\n")) }, enabled = logs.isNotEmpty()) {
                    Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy logs", tint = OpenBoxColors.TextSecondary)
                }
                IconButton(onClick = onClear, enabled = logs.isNotEmpty()) {
                    Icon(Icons.Outlined.DeleteSweep, contentDescription = "Clear logs", tint = OpenBoxColors.TextSecondary)
                }
            }
        )
        CalmHairline()
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp)
        ) {
            items(logs) { line ->
                val color = when {
                    line.contains("ERROR", ignoreCase = true) || line.contains("failed", ignoreCase = true) -> OpenBoxColors.Error
                    line.contains("tunnel established", ignoreCase = true) -> OpenBoxColors.Connected
                    else -> OpenBoxColors.TextSecondary
                }
                Text(
                    text = line,
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall,
                    color = color,
                    modifier = Modifier.padding(vertical = 2.dp)
                )
            }
        }
    }
}

package io.openbox.vpn.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.openbox.vpn.core.ByteFormat
import io.openbox.vpn.data.LiveTrafficState
import io.openbox.vpn.data.OpenBoxProfile
import io.openbox.vpn.data.TrafficCounters
import io.openbox.vpn.data.TrafficSnapshot
import io.openbox.vpn.ui.theme.OpenBoxColors

@Composable
fun DataUsageScreen(
    liveTraffic: LiveTrafficState,
    snapshot: TrafficSnapshot,
    profiles: List<OpenBoxProfile>,
    isConnected: Boolean,
    onRefresh: () -> Unit,
    onReset: () -> Unit,
    onBack: () -> Unit
) {
    LaunchedEffect(Unit) { onRefresh() }

    val profileNames = remember(profiles) { profiles.associate { it.id to it.name } }
    val sortedProfiles = remember(snapshot.byProfile) {
        snapshot.byProfile.entries
            .filter { it.value.totalBytes > 0L }
            .sortedByDescending { it.value.totalBytes }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(OpenBoxColors.Canvas)
    ) {
        SubScreenHeader(
            title = "Data usage",
            onBack = onBack,
            actions = {
                IconButton(onClick = onReset) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = "Reset data usage",
                        tint = OpenBoxColors.TextSecondary
                    )
                }
            }
        )

        LazyColumn(modifier = Modifier.weight(1f)) {
            item {
                SectionLabel("This session")
                Surface(
                    color = OpenBoxColors.Surface,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 4.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 18.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        StatBlock(
                            label = "Upload",
                            total = ByteFormat.bytes(liveTraffic.sessionUpBytes),
                            speed = if (isConnected) "↑ ${ByteFormat.speed(liveTraffic.upSpeedBps)}" else "Idle",
                            accent = OpenBoxColors.TextPrimary
                        )
                        StatBlock(
                            label = "Download",
                            total = ByteFormat.bytes(liveTraffic.sessionDownBytes),
                            speed = if (isConnected) "↓ ${ByteFormat.speed(liveTraffic.downSpeedBps)}" else "Idle",
                            accent = OpenBoxColors.Connected
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
                CalmHairline()
            }

            item {
                SectionLabel("Summary")
                UsageSummaryRow("Today (${snapshot.todayDate})", snapshot.today)
                CalmHairline()
                UsageSummaryRow("All time", snapshot.allTime)
                CalmHairline()
                Spacer(Modifier.height(8.dp))
                SectionLabel("By profile")
            }

            if (sortedProfiles.isEmpty()) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 28.dp)
                    ) {
                        Text(
                            "Usage per profile will appear here once you transfer data.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = OpenBoxColors.TextSecondary
                        )
                    }
                }
            } else {
                items(sortedProfiles, key = { it.key }) { (key, counters) ->
                    UsageSummaryRow(profileNames[key] ?: key, counters)
                    CalmHairline()
                }
            }
        }
    }
}

@Composable
private fun StatBlock(
    label: String,
    total: String,
    speed: String,
    accent: androidx.compose.ui.graphics.Color
) {
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall, color = OpenBoxColors.TextMuted)
        Spacer(Modifier.height(4.dp))
        Text(total, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, color = accent)
        Spacer(Modifier.height(2.dp))
        Text(speed, style = MaterialTheme.typography.bodySmall, color = OpenBoxColors.TextSecondary)
    }
}

@Composable
private fun UsageSummaryRow(title: String, counters: TrafficCounters) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyLarge,
                color = OpenBoxColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                "Out: ${ByteFormat.bytes(counters.upBytes)}  •  In: ${ByteFormat.bytes(counters.downBytes)}",
                style = MaterialTheme.typography.bodySmall,
                color = OpenBoxColors.TextSecondary
            )
        }
        Text(
            ByteFormat.bytes(counters.totalBytes),
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Medium,
            color = OpenBoxColors.TextPrimary
        )
    }
}

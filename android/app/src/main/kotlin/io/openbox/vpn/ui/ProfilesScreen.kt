package io.openbox.vpn.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.openbox.vpn.data.OpenBoxProfile
import io.openbox.vpn.ui.theme.OpenBoxColors

@Composable
fun ProfilesScreen(
    profiles: List<OpenBoxProfile>,
    activeProfileId: String?,
    isBusy: Boolean,
    onBack: () -> Unit,
    onAddProfile: () -> Unit,
    onPingAll: () -> Unit,
    onSelect: (OpenBoxProfile) -> Unit,
    onShare: (OpenBoxProfile) -> Unit,
    onEdit: (OpenBoxProfile) -> Unit,
    onDelete: (OpenBoxProfile) -> Unit
) {
    var selectedGroup by remember { mutableStateOf("All") }
    val groups = remember(profiles) {
        listOf("All") + profiles.map { it.group.ifBlank { "Default" } }.distinct().sorted()
    }
    val visible = remember(profiles, selectedGroup) {
        if (selectedGroup == "All") profiles else profiles.filter { (it.group.ifBlank { "Default" }) == selectedGroup }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(OpenBoxColors.Canvas)
    ) {
        SubScreenHeader(
            title = "Profiles",
            onBack = onBack,
            actions = {
                IconButton(onClick = onPingAll, enabled = !isBusy && profiles.isNotEmpty()) {
                    Icon(Icons.Outlined.Speed, contentDescription = "Ping all", tint = OpenBoxColors.TextSecondary)
                }
            }
        )

        if (isBusy) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth(),
                color = OpenBoxColors.Connected,
                trackColor = OpenBoxColors.SurfaceElevated
            )
        }

        // Soft tonal "+ Add profile" pill matching calm minimal layout
        Row(
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilledTonalButton(
                onClick = onAddProfile,
                shape = RoundedCornerShape(24.dp),
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = OpenBoxColors.SoftAction,
                    contentColor = OpenBoxColors.TextPrimary
                ),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp)
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Add profile", style = MaterialTheme.typography.labelLarge)
            }
        }

        if (groups.size > 2) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 24.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(groups) { g ->
                    FilterChip(
                        selected = selectedGroup == g,
                        onClick = { selectedGroup = g },
                        label = { Text(g) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = OpenBoxColors.SoftAction,
                            selectedLabelColor = OpenBoxColors.TextPrimary
                        )
                    )
                }
            }
        }

        Spacer(Modifier.height(6.dp))
        CalmHairline()

        if (visible.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "No profiles yet. Tap Add profile to import an ovpn:// link or .ovpn file.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = OpenBoxColors.TextSecondary
                )
            }
        } else {
            LazyColumn(modifier = Modifier.weight(1f)) {
                items(visible, key = { it.id }) { p ->
                    val selected = p.id == activeProfileId
                    var menuOpen by remember { mutableStateOf(false) }

                    val ms = p.lastLatencyMs
                    val addrLine = "${p.server}:${p.port}"

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(p) }
                            .padding(horizontal = 24.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioDot(selected = selected)
                        Spacer(Modifier.width(18.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = p.name,
                                style = MaterialTheme.typography.bodyLarge,
                                color = OpenBoxColors.TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = addrLine,
                                style = MaterialTheme.typography.bodySmall,
                                color = OpenBoxColors.TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(6.dp))
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Surface(
                                    color = if (p.proto.equals("tcp", true)) OpenBoxColors.SoftAction else OpenBoxColors.ConnectedTint,
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Text(
                                        text = p.proto.uppercase(),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (p.proto.equals("tcp", true)) OpenBoxColors.TextPrimary else OpenBoxColors.Connected,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                    )
                                }
                                if (selected) {
                                    Text(
                                        text = "Selected",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = OpenBoxColors.Connected
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (ms != null) {
                                val pingColor = OpenBoxColors.latencyColor(ms)
                                Row(
                                    modifier = Modifier
                                        .padding(end = 4.dp)
                                        .clip(RoundedCornerShape(99.dp))
                                        .background(pingColor.copy(alpha = 0.14f))
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(6.dp)
                                            .clip(CircleShape)
                                            .background(pingColor)
                                    )
                                    Spacer(Modifier.width(5.dp))
                                    Text(
                                        text = if (ms < 0) "timeout" else "$ms ms",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = pingColor
                                    )
                                }
                            }
                            Box {
                                IconButton(onClick = { menuOpen = true }) {
                                    Icon(
                                        Icons.Default.MoreVert,
                                        contentDescription = "Options",
                                        tint = OpenBoxColors.TextSecondary
                                    )
                                }
                                DropdownMenu(
                                    expanded = menuOpen,
                                    onDismissRequest = { menuOpen = false },
                                    containerColor = OpenBoxColors.SurfaceElevated
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("Share / QR / JSON") },
                                        leadingIcon = { Icon(Icons.Outlined.Share, null) },
                                        onClick = { menuOpen = false; onShare(p) }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Edit") },
                                        leadingIcon = { Icon(Icons.Outlined.Edit, null) },
                                        onClick = { menuOpen = false; onEdit(p) }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Delete", color = OpenBoxColors.Error) },
                                        leadingIcon = { Icon(Icons.Outlined.Delete, null, tint = OpenBoxColors.Error) },
                                        onClick = { menuOpen = false; onDelete(p) }
                                    )
                                }
                            }
                        }
                    }
                    CalmHairline()
                }
            }
        }
    }
}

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Login
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import io.openbox.vpn.data.AppSettings
import io.openbox.vpn.ui.theme.OpenBoxColors

@Composable
fun AccountScreen(
    settings: AppSettings,
    systemProfileCount: Int,
    isBusy: Boolean,
    onBack: () -> Unit,
    onLogin: (username: String, password: String) -> Unit,
    onSync: () -> Unit,
    onLogout: () -> Unit
) {
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = OpenBoxColors.Connected,
        unfocusedBorderColor = OpenBoxColors.Hairline,
        focusedTextColor = OpenBoxColors.TextPrimary,
        unfocusedTextColor = OpenBoxColors.TextPrimary,
        focusedLabelColor = OpenBoxColors.Connected,
        unfocusedLabelColor = OpenBoxColors.TextSecondary,
        cursorColor = OpenBoxColors.Connected
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(OpenBoxColors.Canvas)
    ) {
        SubScreenHeader(title = "OpenBox Account", onBack = onBack)

        if (isBusy) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth(),
                color = OpenBoxColors.Connected,
                trackColor = OpenBoxColors.SurfaceElevated
            )
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (!settings.isLoggedIn) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(OpenBoxColors.Surface)
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Outlined.Lock, null, tint = OpenBoxColors.Connected, modifier = Modifier.size(22.dp))
                        Column {
                            Text("Optional sign in", style = MaterialTheme.typography.titleMedium, color = OpenBoxColors.TextPrimary)
                            Text("Unlock managed OpenBox profiles (DNS & Google engines).", style = MaterialTheme.typography.bodySmall, color = OpenBoxColors.TextSecondary)
                        }
                    }

                    OutlinedTextField(
                        value = username,
                        onValueChange = { username = it },
                        label = { Text("Username") },
                        singleLine = true,
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("Password") },
                        singleLine = true,
                        visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showPassword = !showPassword }) {
                                Icon(
                                    if (showPassword) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                    contentDescription = "Toggle password",
                                    tint = OpenBoxColors.TextSecondary
                                )
                            }
                        },
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Button(
                        onClick = { onLogin(username.trim(), password) },
                        enabled = !isBusy && username.isNotBlank() && password.isNotBlank(),
                        colors = ButtonDefaults.buttonColors(OpenBoxColors.Connected, OpenBoxColors.Canvas),
                        shape = RoundedCornerShape(24.dp),
                        modifier = Modifier.fillMaxWidth().height(48.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.Login, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Sign in", fontWeight = FontWeight.SemiBold)
                    }
                }
                Text(
                    "You can keep using OpenBox with your own profiles without signing in.",
                    style = MaterialTheme.typography.bodySmall,
                    color = OpenBoxColors.TextMuted
                )
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(OpenBoxColors.Surface)
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(Icons.Outlined.Person, null, tint = OpenBoxColors.Connected, modifier = Modifier.size(26.dp))
                        Column(Modifier.weight(1f)) {
                            Text(settings.authUsername, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = OpenBoxColors.TextPrimary)
                            Text("OpenBox subscription • $systemProfileCount profile(s)", style = MaterialTheme.typography.bodySmall, color = OpenBoxColors.TextSecondary)
                        }
                    }
                    Text(
                        "Managed OpenBox profiles stay protected (cannot be shared, edited, or deleted individually).",
                        style = MaterialTheme.typography.bodySmall,
                        color = OpenBoxColors.TextMuted
                    )
                    Button(
                        onClick = onSync,
                        enabled = !isBusy,
                        colors = ButtonDefaults.buttonColors(OpenBoxColors.Connected, OpenBoxColors.Canvas),
                        shape = RoundedCornerShape(24.dp),
                        modifier = Modifier.fillMaxWidth().height(46.dp)
                    ) {
                        Icon(Icons.Outlined.Sync, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Sync OpenBox profiles")
                    }
                    OutlinedButton(
                        onClick = onLogout,
                        enabled = !isBusy,
                        shape = RoundedCornerShape(24.dp),
                        modifier = Modifier.fillMaxWidth().height(46.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.Logout, null, tint = OpenBoxColors.Error, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Log out & remove system profiles", color = OpenBoxColors.Error)
                    }
                }
            }
        }
    }
}

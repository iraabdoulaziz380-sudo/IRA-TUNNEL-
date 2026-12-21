package com.iratunnel.app.ui.screens

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iratunnel.app.BuildConfig
import com.iratunnel.app.data.model.AppSettings
import com.iratunnel.app.ui.InstalledAppItem
import com.iratunnel.app.ui.theme.IraColors

@Composable
fun SettingsScreen(
    settings: AppSettings,
    installedApps: List<InstalledAppItem>,
    onLoadInstalledApps: () -> Unit,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit
) {
    var showSplitAppsDialog by remember { mutableStateOf(false) }
    var showConnectionOptionsDialog by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "Réglages",
            color = MaterialTheme.colorScheme.onBackground,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold
        )

        SettingSwitchRow(
            title = "Thème sombre",
            subtitle = "Fond noir et bleu nuit avec accents cyan",
            checked = settings.darkTheme,
            onCheckedChange = { checked -> onUpdateSettings { it.copy(darkTheme = checked) } }
        )

        SettingSwitchRow(
            title = "Notifications du tunnel",
            subtitle = "Afficher l'état du VPN dans la barre de notification",
            checked = settings.notificationsEnabled,
            onCheckedChange = { checked -> onUpdateSettings { it.copy(notificationsEnabled = checked) } }
        )

        SettingSwitchRow(
            title = "Reconnexion automatique",
            subtitle = "Relancer ou adapter le tunnel lors d'un changement Wi-Fi / Mobile",
            checked = settings.autoReconnect,
            onCheckedChange = { checked -> onUpdateSettings { it.copy(autoReconnect = checked) } }
        )

        SettingSwitchRow(
            title = "Protection contre les fuites DNS",
            subtitle = "Activer strict_route et hijacking DNS chiffré (DoH)",
            checked = settings.dnsLeakProtection,
            onCheckedChange = { checked -> onUpdateSettings { it.copy(dnsLeakProtection = checked) } }
        )

        // Split tunneling
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(14.dp))
                .clickable {
                    onLoadInstalledApps()
                    showSplitAppsDialog = true
                }
        ) {
            Row(
                modifier = Modifier.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Applications autorisées (Split Tunneling)",
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp
                    )
                    Text(
                        text = if (settings.splitTunnelEnabled) {
                            "${settings.splitTunnelPackages.size} application(s) · Mode ${if (settings.splitTunnelMode == "include") "inclusion" else "exclusion"}"
                        } else {
                            "Désactivé (toutes les applications passent par le VPN)"
                        },
                        color = IraColors.TextSecondary,
                        fontSize = 12.sp
                    )
                }
                Text("Configurer", color = IraColors.CyanGlow, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }

        // Options de connexion (MTU, IPv6, DoH)
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(14.dp))
                .clickable { showConnectionOptionsDialog = true }
        ) {
            Row(
                modifier = Modifier.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Options de connexion",
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp
                    )
                    Text(
                        text = "MTU ${settings.mtu} · IPv6 ${if (settings.ipv6Enabled) "activé" else "désactivé"} · DNS ${settings.dohServer}",
                        color = IraColors.TextSecondary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text("Modifier", color = IraColors.CyanGlow, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }

        // Informations sur l'application & conformité GPL-3.0
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(14.dp))
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "Informations de l'application",
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp
                )
                Text("IRA TUNNEL · v${BuildConfig.VERSION_NAME}", color = IraColors.CyanGlow, fontSize = 13.sp)
                Text("Package : ${BuildConfig.APPLICATION_ID}", color = IraColors.TextSecondary, fontSize = 12.sp)
                Text(
                    text = "Moteur réseau : sing-box / libbox (Licence GNU GPL-3.0). " +
                        "Client VPN local indépendant : aucune configuration n'est envoyée vers un serveur externe.",
                    color = IraColors.TextSecondary,
                    fontSize = 12.sp
                )
            }
        }
    }

    if (showSplitAppsDialog) {
        SplitTunnelDialog(
            settings = settings,
            installedApps = installedApps,
            onDismiss = { showSplitAppsDialog = false },
            onSave = { enabled, mode, selected ->
                onUpdateSettings {
                    it.copy(
                        splitTunnelEnabled = enabled,
                        splitTunnelMode = mode,
                        splitTunnelPackages = selected
                    )
                }
                showSplitAppsDialog = false
            }
        )
    }

    if (showConnectionOptionsDialog) {
        ConnectionOptionsDialog(
            settings = settings,
            onDismiss = { showConnectionOptionsDialog = false },
            onSave = { mtu, ipv6, doh ->
                onUpdateSettings {
                    it.copy(mtu = mtu, ipv6Enabled = ipv6, dohServer = doh)
                }
                showConnectionOptionsDialog = false
            }
        )
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(14.dp))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                Text(
                    text = title,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp
                )
                Text(
                    text = subtitle,
                    color = IraColors.TextSecondary,
                    fontSize = 12.sp
                )
            }
            Switch(checked = checked, onCheckedChange = onCheckedChange)
        }
    }
}

@Composable
private fun SplitTunnelDialog(
    settings: AppSettings,
    installedApps: List<InstalledAppItem>,
    onDismiss: () -> Unit,
    onSave: (Boolean, String, Set<String>) -> Unit
) {
    var enabled by remember { mutableStateOf(settings.splitTunnelEnabled) }
    var mode by remember { mutableStateOf(settings.splitTunnelMode) }
    var selected by remember { mutableStateOf(settings.splitTunnelPackages) }
    var query by remember { mutableStateOf("") }

    val filteredApps = remember(installedApps, query) {
        if (query.isBlank()) installedApps
        else installedApps.filter {
            it.label.contains(query, ignoreCase = true) || it.packageName.contains(query, ignoreCase = true)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Split Tunneling") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Activer le filtrage par application")
                    Switch(checked = enabled, onCheckedChange = { enabled = it })
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = mode == "exclude", onClick = { mode = "exclude" })
                    Text("Exclure cochées", fontSize = 12.sp)
                    RadioButton(selected = mode == "include", onClick = { mode = "include" })
                    Text("Uniquement cochées", fontSize = 12.sp)
                }

                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Filtrer une application…") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                LazyColumn(modifier = Modifier.heightIn(max = 260.dp)) {
                    items(filteredApps, key = { it.packageName }) { app ->
                        val checked = selected.contains(app.packageName)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    selected = if (checked) selected - app.packageName else selected + app.packageName
                                }
                                .padding(vertical = 4.dp)
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = {
                                    selected = if (checked) selected - app.packageName else selected + app.packageName
                                }
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(app.label, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(app.packageName, fontSize = 11.sp, color = IraColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onSave(enabled, mode, selected) }) {
                Text("Enregistrer")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Annuler") }
        }
    )
}

@Composable
private fun ConnectionOptionsDialog(
    settings: AppSettings,
    onDismiss: () -> Unit,
    onSave: (Int, Boolean, String) -> Unit
) {
    var mtu by remember { mutableStateOf(settings.mtu.toString()) }
    var ipv6 by remember { mutableStateOf(settings.ipv6Enabled) }
    var doh by remember { mutableStateOf(settings.dohServer) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Options de connexion") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = mtu,
                    onValueChange = { mtu = it },
                    label = { Text("MTU TUN (1280 - 9000)") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = doh,
                    onValueChange = { doh = it },
                    label = { Text("Serveur DNS chiffré (DoH)") },
                    singleLine = true
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Activer le routage IPv6")
                    Switch(checked = ipv6, onCheckedChange = { ipv6 = it })
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                val safeMtu = mtu.toIntOrNull()?.coerceIn(1280, 9000) ?: 1500
                onSave(safeMtu, ipv6, doh.trim().ifBlank { "https://1.1.1.1/dns-query" })
            }) {
                Text("Appliquer")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Annuler") }
        }
    )
}

package com.iratunnel.app.ui.screens

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.NetworkPing
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iratunnel.app.data.model.ServerProfile
import com.iratunnel.app.data.model.TlsConfig
import com.iratunnel.app.data.model.TransportConfig
import com.iratunnel.app.data.model.VpnProtocol
import com.iratunnel.app.data.parser.CustomFormatCodec
import com.iratunnel.app.ui.theme.IraColors

@Composable
fun ServersScreen(
    profiles: List<ServerProfile>,
    selectedProfileId: String?,
    testingServerId: String?,
    onSelectServer: (String) -> Unit,
    onTestLatency: (ServerProfile) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onRenameServer: (String, String) -> Unit,
    onEditServer: (ServerProfile) -> Unit,
    onDuplicateServer: (String) -> Unit,
    onDeleteServer: (String) -> Unit,
    onImportRawText: (String) -> Unit,
    onImportFromClipboard: () -> Unit,
    onPickFile: () -> Unit,
    onScanQr: () -> Unit,
    onExportText: (String, String) -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    var showImportDialog by remember { mutableStateOf(false) }
    var importText by remember { mutableStateOf("") }

    var editingProfile by remember { mutableStateOf<ServerProfile?>(null) }
    var renamingProfile by remember { mutableStateOf<ServerProfile?>(null) }
    var renameValue by remember { mutableStateOf("") }
    var exportingProfile by remember { mutableStateOf<ServerProfile?>(null) }

    val filtered = remember(profiles, searchQuery) {
        val q = searchQuery.trim().lowercase()
        val list = if (q.isEmpty()) profiles else profiles.filter {
            it.name.lowercase().contains(q) ||
                it.server.lowercase().contains(q) ||
                it.protocol.displayName.lowercase().contains(q) ||
                (it.countryName?.lowercase()?.contains(q) == true)
        }
        list.sortedByDescending { it.isFavorite }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "Serveurs & Configurations",
            color = MaterialTheme.colorScheme.onBackground,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold
        )

        // Barre d'importation rapide
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = { showImportDialog = true },
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Text(" Lien / Texte", fontSize = 12.sp, maxLines = 1)
            }
            OutlinedButton(
                onClick = onImportFromClipboard,
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Default.ContentPaste, contentDescription = null, modifier = Modifier.size(16.dp))
                Text(" Coller", fontSize = 12.sp, maxLines = 1)
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = onPickFile,
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Default.FileOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                Text(" Fichier (.BASS, .IRA VIP...)", fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            OutlinedButton(
                onClick = onScanQr,
                modifier = Modifier.weight(0.75f)
            ) {
                Icon(Icons.Default.QrCodeScanner, contentDescription = null, modifier = Modifier.size(16.dp))
                Text(" QR Code", fontSize = 12.sp, maxLines = 1)
            }
        }

        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = { Text("Rechercher un serveur, pays ou protocole…") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        if (filtered.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = if (profiles.isEmpty()) {
                            "Aucune configuration importée"
                        } else {
                            "Aucun serveur ne correspond à votre recherche"
                        },
                        color = MaterialTheme.colorScheme.onBackground,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 16.sp
                    )
                    Text(
                        text = "Importez vos propres liens (vless://, vmess://, trojan://, ss://, hysteria2://, tuic://) ou fichiers (.json, .BASS, .VIVA, .PROPUL, .IRA VIP, .IRA VIP ++, .PINHOU, .OK, .BOSS).",
                        color = IraColors.TextSecondary,
                        fontSize = 13.sp
                    )
                    Button(onClick = {
                        editingProfile = ServerProfile(
                            name = "Nouveau serveur",
                            protocol = VpnProtocol.VLESS,
                            server = "",
                            port = 443,
                            tls = TlsConfig(enabled = true, security = "tls")
                        )
                    }) {
                        Text("Ajouter manuellement")
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(filtered, key = { it.id }) { profile ->
                    val isSelected = profile.id == selectedProfileId
                    var menuExpanded by remember { mutableStateOf(false) }

                    Surface(
                        color = if (isSelected) IraColors.SurfaceElevated else MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(
                                width = if (isSelected) 1.5.dp else 1.dp,
                                color = if (isSelected) IraColors.CyanGlow else MaterialTheme.colorScheme.outline,
                                shape = RoundedCornerShape(14.dp)
                            )
                            .clickable { onSelectServer(profile.id) }
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = profile.name,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 15.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = buildString {
                                            append(profile.protocol.displayName)
                                            append(" · ")
                                            append("${profile.server}:${profile.port}")
                                            if (!profile.countryName.isNullOrBlank()) {
                                                append(" · ${profile.countryName}")
                                            }
                                        },
                                        color = IraColors.TextSecondary,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(onClick = { onToggleFavorite(profile.id) }) {
                                        Icon(
                                            imageVector = if (profile.isFavorite) Icons.Filled.Star else Icons.Outlined.StarOutline,
                                            contentDescription = "Favori",
                                            tint = if (profile.isFavorite) IraColors.WarningAmber else IraColors.TextSecondary
                                        )
                                    }

                                    Box {
                                        IconButton(onClick = { menuExpanded = true }) {
                                            Icon(Icons.Default.MoreVert, contentDescription = "Actions")
                                        }
                                        DropdownMenu(
                                            expanded = menuExpanded,
                                            onDismissRequest = { menuExpanded = false }
                                        ) {
                                            DropdownMenuItem(
                                                text = { Text("Renommer") },
                                                onClick = {
                                                    menuExpanded = false
                                                    renameValue = profile.name
                                                    renamingProfile = profile
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text("Modifier") },
                                                onClick = {
                                                    menuExpanded = false
                                                    editingProfile = profile
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text("Dupliquer") },
                                                onClick = {
                                                    menuExpanded = false
                                                    onDuplicateServer(profile.id)
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text("Exporter") },
                                                onClick = {
                                                    menuExpanded = false
                                                    exportingProfile = profile
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text("Supprimer", color = IraColors.DangerRed) },
                                                onClick = {
                                                    menuExpanded = false
                                                    onDeleteServer(profile.id)
                                                }
                                            )
                                        }
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val latencyText = when {
                                    testingServerId == profile.id -> "Test en cours…"
                                    profile.lastLatencyMs == null -> "Latence non testée"
                                    profile.lastLatencyMs < 0 -> "Injoignable"
                                    else -> "${profile.lastLatencyMs} ms"
                                }
                                val latencyColor = when {
                                    profile.lastLatencyMs == null -> IraColors.TextSecondary
                                    profile.lastLatencyMs < 0 -> IraColors.DangerRed
                                    profile.lastLatencyMs < 180 -> IraColors.SuccessGreen
                                    else -> IraColors.WarningAmber
                                }
                                Text(
                                    text = latencyText,
                                    color = latencyColor,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium
                                )

                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(
                                        onClick = { onTestLatency(profile) },
                                        enabled = testingServerId != profile.id
                                    ) {
                                        if (testingServerId == profile.id) {
                                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                        } else {
                                            Icon(Icons.Default.NetworkPing, contentDescription = null, modifier = Modifier.size(14.dp))
                                        }
                                        Text(" Tester", fontSize = 12.sp)
                                    }
                                    Button(onClick = { onSelectServer(profile.id) }) {
                                        Text(if (isSelected) "Sélectionné" else "Sélectionner", fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Dialogue d'importation multiple par lien / JSON / format personnalisé
    if (showImportDialog) {
        AlertDialog(
            onDismissRequest = { showImportDialog = false },
            title = { Text("Importer une ou plusieurs configurations") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Collez un ou plusieurs liens (un par ligne) ou un JSON sing-box.",
                        fontSize = 12.sp,
                        color = IraColors.TextSecondary
                    )
                    OutlinedTextField(
                        value = importText,
                        onValueChange = { importText = it },
                        placeholder = { Text("vless://...\nvmess://...\ntrojan://...\nss://...") },
                        minLines = 5,
                        maxLines = 10,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    onImportRawText(importText)
                    importText = ""
                    showImportDialog = false
                }) {
                    Text("Valider et importer")
                }
            },
            dismissButton = {
                TextButton(onClick = { showImportDialog = false }) {
                    Text("Annuler")
                }
            }
        )
    }

    // Dialogue de renommage
    renamingProfile?.let { target ->
        AlertDialog(
            onDismissRequest = { renamingProfile = null },
            title = { Text("Renommer le serveur") },
            text = {
                OutlinedTextField(
                    value = renameValue,
                    onValueChange = { renameValue = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    onRenameServer(target.id, renameValue)
                    renamingProfile = null
                }) {
                    Text("Enregistrer")
                }
            },
            dismissButton = {
                TextButton(onClick = { renamingProfile = null }) {
                    Text("Annuler")
                }
            }
        )
    }

    // Dialogue d'exportation URI ou extension personnalisée
    exportingProfile?.let { target ->
        AlertDialog(
            onDismissRequest = { exportingProfile = null },
            title = { Text("Exporter ${target.name}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Choisissez le format d'exportation :", fontSize = 13.sp)
                    Button(
                        onClick = {
                            onExportText("${target.name}.txt", target.id)
                            exportingProfile = null
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Lien URI standard")
                    }
                    CustomFormatCodec.SUPPORTED_EXTENSIONS.take(4).forEach { ext ->
                        OutlinedButton(
                            onClick = {
                                onExportText("${target.name}.$ext", "${target.id}|$ext")
                                exportingProfile = null
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Format .$ext")
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { exportingProfile = null }) {
                    Text("Fermer")
                }
            }
        )
    }

    // Dialogue d'édition manuelle
    editingProfile?.let { target ->
        EditServerDialog(
            initial = target,
            onDismiss = { editingProfile = null },
            onSave = { updated ->
                onEditServer(updated)
                editingProfile = null
            }
        )
    }
}

@Composable
private fun EditServerDialog(
    initial: ServerProfile,
    onDismiss: () -> Unit,
    onSave: (ServerProfile) -> Unit
) {
    var name by remember { mutableStateOf(initial.name) }
    var server by remember { mutableStateOf(initial.server) }
    var port by remember { mutableStateOf(initial.port.toString()) }
    var uuidOrPass by remember {
        mutableStateOf(
            if (initial.protocol == VpnProtocol.VLESS || initial.protocol == VpnProtocol.VMESS) {
                initial.uuid
            } else {
                initial.password
            }
        )
    }
    var sni by remember { mutableStateOf(initial.tls.sni) }
    var transportType by remember { mutableStateOf(initial.transport.type) }
    var path by remember { mutableStateOf(initial.transport.path) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Configurer (${initial.protocol.displayName})") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Nom du serveur") }, singleLine = true)
                OutlinedTextField(value = server, onValueChange = { server = it }, label = { Text("Adresse / Hôte") }, singleLine = true)
                OutlinedTextField(value = port, onValueChange = { port = it }, label = { Text("Port") }, singleLine = true)
                OutlinedTextField(
                    value = uuidOrPass,
                    onValueChange = { uuidOrPass = it },
                    label = {
                        Text(if (initial.protocol == VpnProtocol.VLESS || initial.protocol == VpnProtocol.VMESS) "UUID" else "Mot de passe")
                    },
                    singleLine = true
                )
                OutlinedTextField(value = sni, onValueChange = { sni = it }, label = { Text("SNI (TLS)") }, singleLine = true)
                OutlinedTextField(value = transportType, onValueChange = { transportType = it }, label = { Text("Transport (tcp, ws, grpc)") }, singleLine = true)
                OutlinedTextField(value = path, onValueChange = { path = it }, label = { Text("Chemin (WebSocket / HTTP)") }, singleLine = true)
            }
        },
        confirmButton = {
            Button(onClick = {
                val parsedPort = port.toIntOrNull() ?: 443
                val updated = initial.copy(
                    name = name.ifBlank { "$server:$parsedPort" },
                    server = server.trim(),
                    port = parsedPort,
                    uuid = if (initial.protocol == VpnProtocol.VLESS || initial.protocol == VpnProtocol.VMESS) uuidOrPass.trim() else initial.uuid,
                    password = if (initial.protocol != VpnProtocol.VLESS && initial.protocol != VpnProtocol.VMESS) uuidOrPass.trim() else initial.password,
                    tls = initial.tls.copy(sni = sni.trim(), enabled = initial.tls.enabled || sni.isNotBlank()),
                    transport = TransportConfig(type = transportType.trim().ifBlank { "tcp" }, path = path.trim(), host = initial.transport.host, serviceName = initial.transport.serviceName),
                    originalUri = ""
                )
                onSave(updated)
            }) {
                Text("Enregistrer")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Annuler") }
        }
    )
}

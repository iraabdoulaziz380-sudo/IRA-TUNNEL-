package com.iratunnel.app

import android.Manifest
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Article
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.iratunnel.app.data.model.TunnelState
import com.iratunnel.app.ui.MainViewModel
import com.iratunnel.app.ui.screens.HomeScreen
import com.iratunnel.app.ui.screens.LogsScreen
import com.iratunnel.app.ui.screens.QrScannerActivity
import com.iratunnel.app.ui.screens.ServersScreen
import com.iratunnel.app.ui.screens.SettingsScreen
import com.iratunnel.app.ui.theme.IraTunnelTheme
import com.iratunnel.app.vpn.EngineController

private enum class MainTab(val label: String) {
    HOME("Accueil"),
    SERVERS("Serveurs"),
    SETTINGS("Réglages"),
    LOGS("Journal")
}

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    private var pendingExportContent: String? = null

    private val vpnPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            EngineController.startVpn(this)
        } else {
            EngineController.onTunnelError("Autorisation VPN refusée par l'utilisateur.")
        }
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ -> }

    private val fileImportLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let { readAndImportUri(it) }
    }

    private val fileExportLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri: Uri? ->
        val content = pendingExportContent ?: return@registerForActivityResult
        pendingExportContent = null
        if (uri != null) {
            runCatching {
                contentResolver.openOutputStream(uri)?.use { stream ->
                    stream.write(content.toByteArray(Charsets.UTF_8))
                }
            }
        }
    }

    private val qrLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            val qrText = result.data?.getStringExtra(QrScannerActivity.EXTRA_QR_RESULT)
            if (!qrText.isNullOrBlank()) {
                viewModel.importConfigurations(qrText, "QR-Code")
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        handleDeepLinkIntent(intent)

        setContent {
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            val profiles by viewModel.profiles.collectAsStateWithLifecycle()
            val selectedId by viewModel.selectedProfileId.collectAsStateWithLifecycle()
            val stats by viewModel.tunnelStats.collectAsStateWithLifecycle()
            val liveLogs by viewModel.liveLogs.collectAsStateWithLifecycle()
            val history by viewModel.history.collectAsStateWithLifecycle()
            val feedback by viewModel.statusFeedback.collectAsStateWithLifecycle()
            val testingServerId by viewModel.testingServerId.collectAsStateWithLifecycle()
            val installedApps by viewModel.installedApps.collectAsStateWithLifecycle()

            var currentTab by remember { mutableStateOf(MainTab.HOME) }
            val snackbarHostState = remember { SnackbarHostState() }

            LaunchedEffect(feedback) {
                feedback?.let {
                    snackbarHostState.showSnackbar(it)
                    viewModel.clearFeedback()
                }
            }

            IraTunnelTheme(darkTheme = settings.darkTheme) {
                Scaffold(
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                    bottomBar = {
                        NavigationBar {
                            NavigationBarItem(
                                selected = currentTab == MainTab.HOME,
                                onClick = { currentTab = MainTab.HOME },
                                icon = { Icon(Icons.Default.Home, contentDescription = null) },
                                label = { Text(MainTab.HOME.label) }
                            )
                            NavigationBarItem(
                                selected = currentTab == MainTab.SERVERS,
                                onClick = { currentTab = MainTab.SERVERS },
                                icon = { Icon(Icons.Default.Dns, contentDescription = null) },
                                label = { Text(MainTab.SERVERS.label) }
                            )
                            NavigationBarItem(
                                selected = currentTab == MainTab.SETTINGS,
                                onClick = { currentTab = MainTab.SETTINGS },
                                icon = { Icon(Icons.Default.Settings, contentDescription = null) },
                                label = { Text(MainTab.SETTINGS.label) }
                            )
                            NavigationBarItem(
                                selected = currentTab == MainTab.LOGS,
                                onClick = { currentTab = MainTab.LOGS },
                                icon = { Icon(Icons.Default.Article, contentDescription = null) },
                                label = { Text(MainTab.LOGS.label) }
                            )
                        }
                    }
                ) { innerPadding ->
                    val modifier = Modifier.padding(innerPadding)
                    androidx.compose.foundation.layout.Box(modifier = modifier) {
                        when (currentTab) {
                            MainTab.HOME -> {
                                val selectedServer = profiles.firstOrNull { it.id == selectedId }
                                HomeScreen(
                                    stats = stats,
                                    selectedServer = selectedServer,
                                    onConnectToggle = {
                                        if (stats.state == TunnelState.CONNECTED || stats.state == TunnelState.CONNECTING) {
                                            EngineController.stopVpn(this@MainActivity)
                                        } else {
                                            requestStartVpn()
                                        }
                                    },
                                    onOpenServers = { currentTab = MainTab.SERVERS }
                                )
                            }
                            MainTab.SERVERS -> {
                                ServersScreen(
                                    profiles = profiles,
                                    selectedProfileId = selectedId,
                                    testingServerId = testingServerId,
                                    onSelectServer = { viewModel.selectProfile(it) },
                                    onTestLatency = { viewModel.testLatency(it) },
                                    onToggleFavorite = { viewModel.toggleFavorite(it) },
                                    onRenameServer = { id, name -> viewModel.renameProfile(id, name) },
                                    onEditServer = { viewModel.updateProfile(it) },
                                    onDuplicateServer = { viewModel.duplicateProfile(it) },
                                    onDeleteServer = { viewModel.deleteProfile(it) },
                                    onImportRawText = { viewModel.importConfigurations(it) },
                                    onImportFromClipboard = { importFromClipboard() },
                                    onPickFile = { fileImportLauncher.launch(arrayOf("*/*")) },
                                    onScanQr = { qrLauncher.launch(Intent(this@MainActivity, QrScannerActivity::class.java)) },
                                    onExportText = { suggestedFileName, payloadRef ->
                                        val parts = payloadRef.split("|")
                                        val profile = profiles.firstOrNull { it.id == parts[0] }
                                        if (profile != null) {
                                            pendingExportContent = if (parts.size > 1) {
                                                viewModel.exportProfileAsCustomFormat(profile, parts[1])
                                            } else {
                                                viewModel.exportProfileAsUri(profile)
                                            }
                                            fileExportLauncher.launch(suggestedFileName)
                                        }
                                    }
                                )
                            }
                            MainTab.SETTINGS -> {
                                SettingsScreen(
                                    settings = settings,
                                    installedApps = installedApps,
                                    onLoadInstalledApps = { viewModel.loadInstalledApps() },
                                    onUpdateSettings = { viewModel.updateSettings(it) }
                                )
                            }
                            MainTab.LOGS -> {
                                LogsScreen(
                                    history = history,
                                    liveLogs = liveLogs,
                                    onExportLogs = {
                                        pendingExportContent = viewModel.buildExportLogsText()
                                        fileExportLauncher.launch("ira-tunnel-logs.txt")
                                    },
                                    onClearLogs = { viewModel.clearLogs() }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleDeepLinkIntent(intent)
    }

    private fun handleDeepLinkIntent(intent: Intent?) {
        val data = intent?.dataString ?: return
        if (data.contains("://")) {
            viewModel.importConfigurations(data, "Lien")
        }
    }

    private fun requestStartVpn() {
        val prepIntent = VpnService.prepare(this)
        if (prepIntent != null) {
            vpnPermissionLauncher.launch(prepIntent)
        } else {
            EngineController.startVpn(this)
        }
    }

    private fun importFromClipboard() {
        val clipboard = getSystemService(ClipboardManager::class.java)
        val text = clipboard?.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty()
        if (text.isBlank()) {
            viewModel.importConfigurations("")
        } else {
            viewModel.importConfigurations(text, "Presse-papiers")
        }
    }

    private fun readAndImportUri(uri: Uri) {
        val fileName = queryDisplayName(uri)
        val content = runCatching {
            contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty()
        }.getOrDefault("")
        viewModel.importConfigurations(content, fileName)
    }

    private fun queryDisplayName(uri: Uri): String? {
        contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val idx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && cursor.moveToFirst()) {
                return cursor.getString(idx)
            }
        }
        return uri.lastPathSegment
    }
}

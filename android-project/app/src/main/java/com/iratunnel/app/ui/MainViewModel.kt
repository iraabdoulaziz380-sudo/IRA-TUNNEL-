package com.iratunnel.app.ui

import android.app.Application
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.iratunnel.app.IraTunnelApplication
import com.iratunnel.app.data.model.AppSettings
import com.iratunnel.app.data.model.ConnectionLogEntry
import com.iratunnel.app.data.model.ServerProfile
import com.iratunnel.app.data.model.TunnelState
import com.iratunnel.app.data.model.TunnelStats
import com.iratunnel.app.data.parser.ConfigParser
import com.iratunnel.app.data.parser.CustomFormatCodec
import com.iratunnel.app.vpn.EngineController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class InstalledAppItem(
    val packageName: String,
    val label: String
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val repo = (application as IraTunnelApplication).repository

    private val _profiles = MutableStateFlow<List<ServerProfile>>(emptyList())
    val profiles: StateFlow<List<ServerProfile>> = _profiles.asStateFlow()

    private val _selectedProfileId = MutableStateFlow<String?>(null)
    val selectedProfileId: StateFlow<String?> = _selectedProfileId.asStateFlow()

    private val _settings = MutableStateFlow(AppSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private val _statusFeedback = MutableStateFlow<String?>(null)
    val statusFeedback: StateFlow<String?> = _statusFeedback.asStateFlow()

    private val _testingServerId = MutableStateFlow<String?>(null)
    val testingServerId: StateFlow<String?> = _testingServerId.asStateFlow()

    private val _installedApps = MutableStateFlow<List<InstalledAppItem>>(emptyList())
    val installedApps: StateFlow<List<InstalledAppItem>> = _installedApps.asStateFlow()

    val tunnelStats: StateFlow<TunnelStats> = EngineController.tunnelStats
    val liveLogs: StateFlow<List<String>> = EngineController.liveLogs
    val history: StateFlow<List<ConnectionLogEntry>> = EngineController.history

    init {
        _profiles.value = repo.loadProfiles()
        _selectedProfileId.value = repo.loadSelectedProfileId() ?: _profiles.value.firstOrNull()?.id
        _settings.value = repo.loadSettings()
        EngineController.refreshHistory()
    }

    fun selectProfile(profileId: String) {
        _selectedProfileId.value = profileId
        repo.saveSelectedProfileId(profileId)
    }

    fun toggleFavorite(profileId: String) {
        val updated = _profiles.value.map {
            if (it.id == profileId) it.copy(isFavorite = !it.isFavorite) else it
        }
        persistProfiles(updated)
    }

    fun renameProfile(profileId: String, newName: String) {
        val clean = newName.trim()
        if (clean.isBlank()) return
        val updated = _profiles.value.map {
            if (it.id == profileId) it.copy(name = clean) else it
        }
        persistProfiles(updated)
    }

    fun updateProfile(updatedProfile: ServerProfile) {
        runCatching { ConfigParser.validateProfile(updatedProfile) }
            .onFailure {
                _statusFeedback.value = it.message
                return
            }
        val exists = _profiles.value.any { it.id == updatedProfile.id }
        val next = if (exists) {
            _profiles.value.map { if (it.id == updatedProfile.id) updatedProfile else it }
        } else {
            listOf(updatedProfile) + _profiles.value
        }
        persistProfiles(next)
        if (_selectedProfileId.value == null) {
            selectProfile(updatedProfile.id)
        }
        _statusFeedback.value = "Serveur enregistré : ${updatedProfile.name}"
    }

    fun duplicateProfile(profileId: String) {
        val source = _profiles.value.firstOrNull { it.id == profileId } ?: return
        val copy = source.copy(
            id = java.util.UUID.randomUUID().toString(),
            name = "${source.name} (copie)",
            createdAt = System.currentTimeMillis()
        )
        persistProfiles(listOf(copy) + _profiles.value)
        _statusFeedback.value = "Serveur dupliqué : ${copy.name}"
    }

    fun deleteProfile(profileId: String) {
        val updated = _profiles.value.filterNot { it.id == profileId }
        persistProfiles(updated)
        if (_selectedProfileId.value == profileId) {
            val fallback = updated.firstOrNull()?.id
            _selectedProfileId.value = fallback
            repo.saveSelectedProfileId(fallback)
        }
    }

    fun importConfigurations(rawText: String, fileName: String? = null) {
        runCatching {
            ConfigParser.parseBatch(rawText, fileName)
        }.onSuccess { result ->
            if (result.profiles.isNotEmpty()) {
                val merged = result.profiles + _profiles.value
                persistProfiles(merged)
                if (_selectedProfileId.value == null) {
                    selectProfile(result.profiles.first().id)
                }
                val errNote = if (result.errors.isNotEmpty()) " (${result.errors.size} ignorée(s))" else ""
                _statusFeedback.value = "${result.profiles.size} configuration(s) importée(s)$errNote."
                EngineController.appendLog("Importation réussie : ${result.profiles.size} profil(s).")
            } else {
                val reason = result.errors.firstOrNull() ?: "Aucune configuration valide détectée."
                _statusFeedback.value = reason
            }
        }.onFailure { err ->
            _statusFeedback.value = err.message ?: "Impossible d'importer la configuration."
        }
    }

    fun exportProfileAsUri(profile: ServerProfile): String = ConfigParser.exportToUri(profile)

    fun exportProfileAsCustomFormat(profile: ServerProfile, extensionTag: String): String {
        val rawUri = ConfigParser.exportToUri(profile)
        return CustomFormatCodec.encodeEnvelope(
            extensionTag = extensionTag,
            name = profile.name,
            rawPayload = rawUri,
            encodeBase64 = false
        )
    }

    fun testLatency(profile: ServerProfile) {
        viewModelScope.launch {
            _testingServerId.value = profile.id
            val latency = EngineController.measureServerLatencyMs(profile)
            val updated = _profiles.value.map {
                if (it.id == profile.id) it.copy(lastLatencyMs = latency ?: -1L) else it
            }
            persistProfiles(updated)
            _testingServerId.value = null
            _statusFeedback.value = if (latency != null) {
                "${profile.name} : ${latency} ms"
            } else {
                "${profile.name} : serveur injoignable"
            }
        }
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        val next = transform(_settings.value)
        _settings.value = next
        repo.saveSettings(next)
    }

    fun loadInstalledApps() {
        if (_installedApps.value.isNotEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            val pm = getApplication<Application>().packageManager
            val selfPkg = getApplication<Application>().packageName
            val apps = pm.getInstalledApplications(PackageManager.GET_META_DATA)
                .filter { info ->
                    info.packageName != selfPkg &&
                        (info.flags and ApplicationInfo.FLAG_SYSTEM) == 0
                }
                .map { info ->
                    InstalledAppItem(
                        packageName = info.packageName,
                        label = pm.getApplicationLabel(info).toString()
                    )
                }
                .sortedBy { it.label.lowercase() }
            withContext(Dispatchers.Main) {
                _installedApps.value = apps
            }
        }
    }

    fun clearFeedback() {
        _statusFeedback.value = null
    }

    fun buildExportLogsText(): String {
        val sb = StringBuilder()
        sb.appendLine("=== IRA TUNNEL - JOURNAL DE CONNEXION ===")
        history.value.forEach { entry ->
            sb.appendLine("${entry.serverName} [${entry.protocol}] | ${entry.status} | Début=${entry.connectedAt} | Fin=${entry.disconnectedAt ?: "-"} | Erreur=${entry.errorMessage ?: "aucune"}")
        }
        sb.appendLine("\n=== JOURNAUX MOTEUR (SING-BOX / LIBBOX) ===")
        liveLogs.value.forEach { line -> sb.appendLine(line) }
        return sb.toString()
    }

    fun clearLogs() {
        EngineController.clearLogs()
    }

    fun disconnectIfRunning() {
        val state = tunnelStats.value.state
        if (state == TunnelState.CONNECTED || state == TunnelState.CONNECTING) {
            EngineController.stopVpn(getApplication())
        }
    }

    private fun persistProfiles(list: List<ServerProfile>) {
        _profiles.value = list
        repo.saveProfiles(list)
    }
}

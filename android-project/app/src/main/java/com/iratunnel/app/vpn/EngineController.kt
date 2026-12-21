package com.iratunnel.app.vpn

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.iratunnel.app.IraTunnelApplication
import com.iratunnel.app.data.model.ConnectionLogEntry
import com.iratunnel.app.data.model.ServerProfile
import com.iratunnel.app.data.model.TunnelState
import com.iratunnel.app.data.model.TunnelStats
import com.iratunnel.app.data.parser.SecretRedactor
import io.nekohasekai.libbox.CommandClient
import io.nekohasekai.libbox.CommandClientHandler
import io.nekohasekai.libbox.CommandClientOptions
import io.nekohasekai.libbox.ConnectionEvents
import io.nekohasekai.libbox.Libbox
import io.nekohasekai.libbox.LogIterator
import io.nekohasekai.libbox.OutboundGroupItemIterator
import io.nekohasekai.libbox.OutboundGroupIterator
import io.nekohasekai.libbox.StatusMessage
import io.nekohasekai.libbox.StringIterator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object EngineController {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _tunnelStats = MutableStateFlow(TunnelStats())
    val tunnelStats: StateFlow<TunnelStats> = _tunnelStats.asStateFlow()

    private val _liveLogs = MutableStateFlow<List<String>>(emptyList())
    val liveLogs: StateFlow<List<String>> = _liveLogs.asStateFlow()

    private val _history = MutableStateFlow<List<ConnectionLogEntry>>(emptyList())
    val history: StateFlow<List<ConnectionLogEntry>> = _history.asStateFlow()

    private var commandClient: CommandClient? = null
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

    fun startVpn(context: Context) {
        val intent = Intent(context, IraVpnService::class.java).apply {
            action = IraVpnService.ACTION_START
        }
        ContextCompat.startForegroundService(context, intent)
    }

    fun stopVpn(context: Context) {
        val intent = Intent(context, IraVpnService::class.java).apply {
            action = IraVpnService.ACTION_STOP
        }
        context.startService(intent)
    }

    fun updateState(state: TunnelState) {
        _tunnelStats.update { it.copy(state = state, errorMessage = if (state == TunnelState.CONNECTING) null else it.errorMessage) }
    }

    fun onTunnelConnected(connectedSinceMillis: Long) {
        _tunnelStats.update {
            it.copy(
                state = TunnelState.CONNECTED,
                connectedSinceMillis = connectedSinceMillis,
                errorMessage = null
            )
        }
        appendLog("Tunnel sing-box établi avec succès.")
        attachCommandClient()
        fetchPublicIpThroughTunnel()
    }

    fun onTunnelDisconnected(errorMessage: String?) {
        detachCommandClient()
        _tunnelStats.value = TunnelStats(
            state = TunnelState.DISCONNECTED,
            errorMessage = errorMessage
        )
        appendLog("Tunnel fermé proprement.")
    }

    fun onTunnelError(errorMessage: String) {
        detachCommandClient()
        _tunnelStats.value = TunnelStats(
            state = TunnelState.ERROR,
            errorMessage = errorMessage
        )
    }

    fun refreshHistory() {
        _history.value = IraTunnelApplication.instance.repository.loadHistory()
    }

    fun appendLog(line: String) {
        val redacted = SecretRedactor.redact(line)
        val stamped = "[${timeFormat.format(Date())}] $redacted"
        _liveLogs.update { current -> (listOf(stamped) + current).take(250) }
    }

    fun clearLogs() {
        _liveLogs.value = emptyList()
        IraTunnelApplication.instance.repository.saveHistory(emptyList())
        _history.value = emptyList()
    }

    private fun attachCommandClient() {
        detachCommandClient()
        scope.launch {
            val options = CommandClientOptions().apply {
                addCommand(Libbox.CommandStatus)
                addCommand(Libbox.CommandLog)
                statusInterval = 1_000_000_000L // 1 seconde en nanosecondes
            }
            val handler = object : CommandClientHandler {
                override fun connected() = Unit
                override fun disconnected(message: String?) {
                    if (!message.isNullOrBlank()) appendLog("Flux moteur terminé : $message")
                }

                override fun setDefaultLogLevel(level: Int) = Unit
                override fun clearLogs() {
                    _liveLogs.value = emptyList()
                }

                override fun writeLogs(messageList: LogIterator) {
                    while (messageList.hasNext()) {
                        val entry = messageList.next()
                        appendLog(entry.message)
                    }
                }

                override fun writeStatus(message: StatusMessage) {
                    _tunnelStats.update { current ->
                        current.copy(
                            uplinkBytesPerSec = message.uplink,
                            downlinkBytesPerSec = message.downlink,
                            uplinkTotalBytes = message.uplinkTotal,
                            downlinkTotalBytes = message.downlinkTotal
                        )
                    }
                }

                override fun writeGroups(message: OutboundGroupIterator?) = Unit
                override fun writeOutbounds(message: OutboundGroupItemIterator?) = Unit
                override fun initializeClashMode(modeList: StringIterator?, currentMode: String?) = Unit
                override fun updateClashMode(newMode: String?) = Unit
                override fun writeConnectionEvents(events: ConnectionEvents?) = Unit
            }

            val client = CommandClient(handler, options)
            commandClient = client
            runCatching { client.connect() }
        }
    }

    private fun detachCommandClient() {
        runCatching { commandClient?.disconnect() }
        commandClient = null
    }

    private fun fetchPublicIpThroughTunnel() {
        scope.launch {
            val ip = runCatching {
                val url = URL("https://api.ipify.org")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 5000
                    readTimeout = 5000
                    requestMethod = "GET"
                }
                conn.inputStream.bufferedReader().use { it.readText().trim() }
            }.getOrNull()
            if (!ip.isNullOrBlank() && _tunnelStats.value.state == TunnelState.CONNECTED) {
                _tunnelStats.update { it.copy(publicIp = ip) }
            }
        }
    }

    /**
     * Mesure réelle de la latence TCP vers le serveur distant (aucune simulation).
     */
    suspend fun measureServerLatencyMs(profile: ServerProfile): Long? = withContext(Dispatchers.IO) {
        if (profile.server.isBlank() || profile.port !in 1..65535) return@withContext null
        runCatching {
            val start = System.nanoTime()
            Socket().use { socket ->
                socket.connect(InetSocketAddress(profile.server, profile.port), 4000)
            }
            ((System.nanoTime() - start) / 1_000_000L).coerceAtLeast(1L)
        }.getOrNull()
    }
}

package com.iratunnel.app.vpn

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.net.IpPrefix
import android.net.ProxyInfo
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.Log
import androidx.core.app.NotificationCompat
import com.iratunnel.app.IraTunnelApplication
import com.iratunnel.app.MainActivity
import com.iratunnel.app.R
import com.iratunnel.app.data.model.ConnectionLogEntry
import com.iratunnel.app.data.model.TunnelState
import com.iratunnel.app.data.parser.SecretRedactor
import com.iratunnel.app.data.parser.SingBoxConfigBuilder
import io.nekohasekai.libbox.CommandServer
import io.nekohasekai.libbox.CommandServerHandler
import io.nekohasekai.libbox.Libbox
import io.nekohasekai.libbox.OverrideOptions
import io.nekohasekai.libbox.PlatformInterface
import io.nekohasekai.libbox.SystemProxyStatus
import io.nekohasekai.libbox.TunOptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.InetAddress

class IraVpnService : VpnService(), CommandServerHandler {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var commandServer: CommandServer? = null
    private var tunFd: ParcelFileDescriptor? = null
    private var activeHistoryId: String? = null
    private var activeServerName: String = ""
    private var activeProtocol: String = ""
    private var connectedTimestamp: Long = 0L

    private val platformInterface: PlatformInterface = object : IraPlatformInterface() {
        override fun autoDetectInterfaceControl(fd: Int) {
            if (!protect(fd)) {
                EngineController.appendLog("Alerte : protect(fd=$fd) refusé par Android.")
            }
        }
            protect(fd)
        }

        override fun openTun(options: TunOptions): Int {
            return establishTunInterface(options)
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopTunnel(reason = "Arrêt demandé par l'utilisateur")
                return START_NOT_STICKY
            }
            ACTION_START, null -> {
                startForegroundNotification("Connexion en cours…", TunnelState.CONNECTING)
                startTunnel()
                return START_NOT_STICKY
            }
            else -> return START_NOT_STICKY
        }
    }

    private fun startTunnel() {
        if (EngineController.tunnelStats.value.state == TunnelState.CONNECTED ||
            EngineController.tunnelStats.value.state == TunnelState.CONNECTING
        ) {
            if (commandServer != null && tunFd != null) return
        }

        EngineController.updateState(TunnelState.CONNECTING)
        serviceScope.launch {
            val app = IraTunnelApplication.instance
            val repo = app.repository
            val profiles = repo.loadProfiles()
            val selectedId = repo.loadSelectedProfileId()
            val profile = profiles.firstOrNull { it.id == selectedId }

            if (profile == null) {
                failAndStop("Aucun serveur sélectionné.")
                return@launch
            }

            if (prepare(this@IraVpnService) != null) {
                failAndStop("Autorisation VPN Android non accordée.")
                return@launch
            }

            val settings = repo.loadSettings()
            activeServerName = profile.name
            activeProtocol = profile.protocol.displayName
            connectedTimestamp = System.currentTimeMillis()

            val configJson = runCatching {
                SingBoxConfigBuilder.buildConfig(profile, settings)
            }.getOrElse { err ->
                failAndStop("Échec de génération sing-box : ${err.message}")
                return@launch
            }

            runCatching {
                app.initializeLibbox()
                Libbox.checkConfig(configJson)
            }.onFailure { err ->
                failAndStop("Configuration invalide pour sing-box : ${SecretRedactor.redact(err.message ?: "erreur inconnue")}")
                return@launch
            }

            DefaultNetworkMonitor.start()

            try {
                val server = CommandServer(this@IraVpnService, platformInterface)
                server.start()
                commandServer = server

                val overrides = OverrideOptions().apply {
                    autoRedirect = false
                    if (settings.splitTunnelEnabled && settings.splitTunnelPackages.isNotEmpty()) {
                        if (settings.splitTunnelMode == "include") {
                            val list = (settings.splitTunnelPackages - packageName).distinct()
                            includePackage = IraPlatformInterface.StringArrayIterator(list.iterator())
                        } else {
                            val list = (settings.splitTunnelPackages + packageName).distinct()
                            excludePackage = IraPlatformInterface.StringArrayIterator(list.iterator())
                        }
                    } else {
                        excludePackage = IraPlatformInterface.StringArrayIterator(listOf(packageName).iterator())
                    }
                }

                server.startOrReloadService(configJson, overrides)

                // Vérifier strictement que le descripteur TUN a réellement été ouvert par libbox
                if (tunFd == null) {
                    failAndStop("Le moteur sing-box n'a pas pu ouvrir l'interface TUN.")
                    return@launch
                }

                connectedTimestamp = System.currentTimeMillis()
                recordHistoryStart(activeServerName, activeProtocol)
                EngineController.onTunnelConnected(connectedTimestamp)

                withContext(Dispatchers.Main) {
                    startForegroundNotification("Connecté à $activeServerName", TunnelState.CONNECTED)
                }
            } catch (e: Exception) {
                val cleanErr = SecretRedactor.redact(e.message ?: "Erreur de démarrage du moteur libbox")
                failAndStop(cleanErr)
            }
        }
    }

    private fun establishTunInterface(options: TunOptions): Int {
        if (prepare(this) != null) error("Permission VPN Android requise")

        val settings = IraTunnelApplication.instance.repository.loadSettings()
        val builder = Builder()
            .setSession("IRA TUNNEL")
            .setMtu(options.mtu.takeIf { it > 0 } ?: settings.mtu)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            builder.setMetered(false)
        }

        val inet4Address = options.inet4Address
        while (inet4Address.hasNext()) {
            val addr = inet4Address.next()
            builder.addAddress(addr.address(), addr.prefix())
        }

        if (settings.ipv6Enabled) {
            val inet6Address = options.inet6Address
            while (inet6Address.hasNext()) {
                val addr = inet6Address.next()
                builder.addAddress(addr.address(), addr.prefix())
            }
        }

        if (options.autoRoute) {
            val dnsMode = options.dnsMode?.value
            if (dnsMode != Libbox.DNSModeDisabled) {
                val dnsServers = options.dnsServerAddress
                while (dnsServers.hasNext()) {
                    builder.addDnsServer(dnsServers.next())
                }
            } else if (settings.dnsLeakProtection) {
                builder.addDnsServer("172.19.0.2")
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val inet4Routes = options.inet4RouteAddress
                if (inet4Routes.hasNext()) {
                    while (inet4Routes.hasNext()) {
                        val rp = inet4Routes.next()
                        builder.addRoute(IpPrefix(InetAddress.getByName(rp.address()), rp.prefix()))
                    }
                } else {
                    builder.addRoute("0.0.0.0", 0)
                }

                if (settings.ipv6Enabled) {
                    val inet6Routes = options.inet6RouteAddress
                    if (inet6Routes.hasNext()) {
                        while (inet6Routes.hasNext()) {
                            val rp = inet6Routes.next()
                            builder.addRoute(IpPrefix(InetAddress.getByName(rp.address()), rp.prefix()))
                        }
                    } else {
                        builder.addRoute("::", 0)
                    }
                }

                val exclude4 = options.inet4RouteExcludeAddress
                while (exclude4.hasNext()) {
                    val rp = exclude4.next()
                    builder.excludeRoute(IpPrefix(InetAddress.getByName(rp.address()), rp.prefix()))
                }
            } else {
                val inet4Routes = options.inet4RouteRange
                if (inet4Routes.hasNext()) {
                    while (inet4Routes.hasNext()) {
                        val rp = inet4Routes.next()
                        builder.addRoute(rp.address(), rp.prefix())
                    }
                } else {
                    builder.addRoute("0.0.0.0", 0)
                }
            }

            // Split tunneling par application
            val includePkgs = options.includePackage
            if (includePkgs.hasNext()) {
                while (includePkgs.hasNext()) {
                    runCatching { builder.addAllowedApplication(includePkgs.next()) }
                }
            } else {
                val excludePkgs = options.excludePackage
                while (excludePkgs.hasNext()) {
                    runCatching { builder.addDisallowedApplication(excludePkgs.next()) }
                }
                // Toujours exclure IRA TUNNEL pour éviter une boucle réseau
                runCatching { builder.addDisallowedApplication(packageName) }
            }
        }

        if (options.isHTTPProxyEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val bypass = mutableListOf<String>()
            val bypassIter = options.httpProxyBypassDomain
            while (bypassIter.hasNext()) bypass.add(bypassIter.next())
            builder.setHttpProxy(ProxyInfo.buildDirectProxy(options.httpProxyServer, options.httpProxyServerPort, bypass))
        }

        val pfd = builder.establish() ?: error("VpnService.Builder.establish() a retourné null")
        tunFd = pfd
        return pfd.fd
    }

    private fun stopTunnel(reason: String? = null) {
        EngineController.updateState(TunnelState.DISCONNECTING)
        serviceScope.launch {
            closeResources()
            recordHistoryEnd(status = "Déconnecté", error = reason)
            EngineController.onTunnelDisconnected(errorMessage = null)
            withContext(Dispatchers.Main) {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
    }

    private suspend fun failAndStop(errorMessage: String) {
        Log.e(TAG, "Erreur tunnel : $errorMessage")
        closeResources()
        recordHistoryEnd(status = "Échec", error = errorMessage)
        EngineController.appendLog("ERREUR: $errorMessage")
        EngineController.onTunnelError(errorMessage)
        withContext(Dispatchers.Main) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun closeResources() {
        runCatching { commandServer?.closeService() }
        runCatching { commandServer?.close() }
        commandServer = null
        runCatching { tunFd?.close() }
        tunFd = null
        DefaultNetworkMonitor.stop()
    }

    override fun onRevoke() {
        stopTunnel(reason = "Autorisation VPN révoquée par le système")
    }

    override fun onDestroy() {
        closeResources()
        serviceScope.cancel()
        super.onDestroy()
    }

    // CommandServerHandler
    override fun serviceStop() {
        stopTunnel()
    }

    override fun serviceReload() {
        // Rechargement sécurisé déclenché par libbox
    }

    override fun getSystemProxyStatus(): SystemProxyStatus = SystemProxyStatus().apply {
        available = false
        enabled = false
    }

    override fun setSystemProxyEnabled(isEnabled: Boolean) = Unit

    override fun triggerNativeCrash() = Unit

    override fun writeDebugMessage(message: String?) {
        if (!message.isNullOrBlank()) {
            EngineController.appendLog(SecretRedactor.redact(message))
        }
    }

    override fun connectSSHAgent(): Int = -1

    private fun recordHistoryStart(serverName: String, protocol: String) {
        val repo = IraTunnelApplication.instance.repository
        val entry = ConnectionLogEntry(
            serverName = serverName,
            protocol = protocol,
            connectedAt = connectedTimestamp,
            status = "Connecté"
        )
        activeHistoryId = entry.id
        val current = repo.loadHistory().toMutableList()
        current.add(0, entry)
        repo.saveHistory(current)
        EngineController.refreshHistory()
    }

    private fun recordHistoryEnd(status: String, error: String?) {
        val repo = IraTunnelApplication.instance.repository
        val now = System.currentTimeMillis()
        val current = repo.loadHistory().toMutableList()
        val idx = activeHistoryId?.let { id -> current.indexOfFirst { it.id == id } } ?: -1
        if (idx >= 0) {
            current[idx] = current[idx].copy(
                disconnectedAt = now,
                status = status,
                errorMessage = error
            )
        } else if (activeServerName.isNotBlank()) {
            current.add(
                0,
                ConnectionLogEntry(
                    serverName = activeServerName,
                    protocol = activeProtocol,
                    connectedAt = connectedTimestamp.takeIf { it > 0 } ?: now,
                    disconnectedAt = now,
                    status = status,
                    errorMessage = error
                )
            )
        }
        activeHistoryId = null
        repo.saveHistory(current)
        EngineController.refreshHistory()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.vpn_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.vpn_channel_desc)
            }
            IraTunnelApplication.instance.notificationManager.createNotificationChannel(channel)
        }
    }

    private fun startForegroundNotification(text: String, state: TunnelState) {
        val settings = IraTunnelApplication.instance.repository.loadSettings()
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, IraVpnService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_vpn_notification)
            .setContentTitle("IRA TUNNEL")
            .setContentText(text)
            .setContentIntent(openAppIntent)
            .setOngoing(true)
            .setSilent(!settings.notificationsEnabled)

        if (state == TunnelState.CONNECTED || state == TunnelState.CONNECTING) {
            builder.addAction(0, "Déconnecter", stopIntent)
        }
        startForeground(NOTIFICATION_ID, builder.build())
    }

    companion object {
        private const val TAG = "IraVpnService"
        private const val CHANNEL_ID = "ira_tunnel_vpn_channel"
        private const val NOTIFICATION_ID = 4101
        const val ACTION_START = "com.iratunnel.app.ACTION_START"
        const val ACTION_STOP = "com.iratunnel.app.ACTION_STOP"
    }
}

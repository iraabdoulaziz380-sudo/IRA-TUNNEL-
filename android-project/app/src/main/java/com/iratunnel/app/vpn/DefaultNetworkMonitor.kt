package com.iratunnel.app.vpn

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.iratunnel.app.IraTunnelApplication
import io.nekohasekai.libbox.InterfaceUpdateListener
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.net.NetworkInterface

object DefaultNetworkMonitor {

    private val monitorScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    var defaultNetwork: Network? = null
        private set

    @Volatile
    private var listener: InterfaceUpdateListener? = null

    @Volatile
    private var lastReportedInterface: String = ""

    private var callback: ConnectivityManager.NetworkCallback? = null

    fun start() {
        val cm = IraTunnelApplication.instance.connectivity
        defaultNetwork = findBestPhysicalNetwork(cm)

        if (callback != null) return

        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()

        val networkCallback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                if (isNonVpnInternetNetwork(cm, network)) {
                    defaultNetwork = network
                    notifyListener(network)
                }
            }

            override fun onCapabilitiesChanged(
                network: Network,
                networkCapabilities: NetworkCapabilities
            ) {
                if (!networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN) ||
                    networkCapabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
                ) {
                    return
                }
                if (defaultNetwork == null || network == defaultNetwork) {
                    defaultNetwork = network
                    notifyListener(network)
                }
            }

            override fun onLost(network: Network) {
                if (defaultNetwork == network) {
                    val next = findBestPhysicalNetwork(cm)
                    defaultNetwork = next
                    notifyListener(next)
                }
            }
        }

        callback = networkCallback
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                cm.registerBestMatchingNetworkCallback(
                    request,
                    networkCallback,
                    Handler(Looper.getMainLooper())
                )
            } else {
                cm.registerNetworkCallback(request, networkCallback)
            }
        }.onFailure { err ->
            EngineController.appendLog("Alerte réseau : impossible de surveiller l'interface (${err.message}).")
        }
    }

    fun stop() {
        val cm = IraTunnelApplication.instance.connectivity
        callback?.let {
            runCatching { cm.unregisterNetworkCallback(it) }
        }
        callback = null
        listener = null
        lastReportedInterface = ""
    }

    fun setListener(newListener: InterfaceUpdateListener?) {
        listener = newListener
        val cm = IraTunnelApplication.instance.connectivity
        val physical = getPhysicalNetwork() ?: findBestPhysicalNetwork(cm)
        defaultNetwork = physical
        notifyListener(physical)
    }

    /**
     * Retourne toujours un réseau physique non-VPN (Wi-Fi / 4G / Ethernet),
     * même non validé par Android (utile pour les forfaits / portails captifs mobiles).
     */
    fun getPhysicalNetwork(): Network? {
        val cm = IraTunnelApplication.instance.connectivity
        val current = defaultNetwork
        if (current != null && isNonVpnInternetNetwork(cm, current)) {
            return current
        }
        val best = findBestPhysicalNetwork(cm)
        defaultNetwork = best
        return best
    }

    private fun findBestPhysicalNetwork(cm: ConnectivityManager): Network? {
        val active = cm.activeNetwork
        if (active != null && isNonVpnInternetNetwork(cm, active)) {
            return active
        }
        val candidates = cm.allNetworks.filter { isNonVpnInternetNetwork(cm, it) }
        if (candidates.isEmpty()) return null
        return candidates.firstOrNull { net ->
            cm.getNetworkCapabilities(net)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
        } ?: candidates.first()
    }

    private fun isNonVpnInternetNetwork(cm: ConnectivityManager, network: Network): Boolean {
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN) &&
            !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
    }

    private fun notifyListener(network: Network?) {
        monitorScope.launch {
            val target = listener ?: return@launch
            val cm = IraTunnelApplication.instance.connectivity
            if (network == null) {
                if (lastReportedInterface.isNotEmpty()) {
                    lastReportedInterface = ""
                    EngineController.appendLog("Aucune interface physique (Wi-Fi / Mobile) détectée.")
                }
                target.updateDefaultInterface("", -1, false, false)
                return@launch
            }

            // Attendre brièvement que Android remplisse LinkProperties lors d'une bascule Wi-Fi / 4.5G
            repeat(10) {
                val linkProps = cm.getLinkProperties(network)
                val ifaceName = linkProps?.interfaceName.orEmpty()
                if (ifaceName.isNotBlank()) {
                    val ifaceIndex = runCatching {
                        NetworkInterface.getByName(ifaceName)?.index ?: -1
                    }.getOrDefault(-1)
                    if (ifaceIndex >= 0) {
                        val caps = cm.getNetworkCapabilities(network)
                        val isExpensive = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == false
                        if (lastReportedInterface != ifaceName) {
                            lastReportedInterface = ifaceName
                            val kind = when {
                                caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true -> "Wi-Fi"
                                caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true -> "Mobile"
                                else -> "Réseau"
                            }
                            EngineController.appendLog("Interface physique active : $kind ($ifaceName)")
                        }
                        target.updateDefaultInterface(ifaceName, ifaceIndex, isExpensive, false)
                        return@launch
                    }
                }
                delay(100L)
            }
        }
    }
}

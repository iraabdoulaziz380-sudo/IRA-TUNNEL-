package com.iratunnel.app.vpn

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import com.iratunnel.app.IraTunnelApplication
import io.nekohasekai.libbox.InterfaceUpdateListener
import java.net.NetworkInterface

object DefaultNetworkMonitor {

    @Volatile
    var defaultNetwork: Network? = null
        private set

    @Volatile
    private var listener: InterfaceUpdateListener? = null

    private var callback: ConnectivityManager.NetworkCallback? = null

    fun start() {
        val cm = IraTunnelApplication.instance.connectivity
        defaultNetwork = cm.activeNetwork

        if (callback != null) return

        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()

        val networkCallback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                defaultNetwork = network
                notifyListener(network)
            }

            override fun onCapabilitiesChanged(
                network: Network,
                networkCapabilities: NetworkCapabilities
            ) {
                if (defaultNetwork == null || network == defaultNetwork) {
                    defaultNetwork = network
                    notifyListener(network)
                }
            }

            override fun onLost(network: Network) {
                if (defaultNetwork == network) {
                    val active = cm.activeNetwork
                    defaultNetwork = active
                    notifyListener(active)
                }
            }
        }

        callback = networkCallback
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            cm.registerBestMatchingNetworkCallback(request, networkCallback, android.os.Handler(android.os.Looper.getMainLooper()))
        } else {
            cm.registerNetworkCallback(request, networkCallback)
        }
    }

    fun stop() {
        val cm = IraTunnelApplication.instance.connectivity
        callback?.let {
            runCatching { cm.unregisterNetworkCallback(it) }
        }
        callback = null
        listener = null
    }

    fun setListener(newListener: InterfaceUpdateListener?) {
        listener = newListener
        notifyListener(defaultNetwork)
    }

    private fun notifyListener(network: Network?) {
        val target = listener ?: return
        val cm = IraTunnelApplication.instance.connectivity
        if (network == null) {
            target.updateDefaultInterface("", -1, false, false)
            return
        }
        val linkProps = cm.getLinkProperties(network)
        val caps = cm.getNetworkCapabilities(network)
        val ifaceName = linkProps?.interfaceName.orEmpty()
        if (ifaceName.isBlank()) {
            target.updateDefaultInterface("", -1, false, false)
            return
        }
        val ifaceIndex = runCatching { NetworkInterface.getByName(ifaceName)?.index ?: -1 }.getOrDefault(-1)
        val isExpensive = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == false
        target.updateDefaultInterface(ifaceName, ifaceIndex, isExpensive, false)
    }
}

package com.iratunnel.app.vpn

import android.annotation.SuppressLint
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Process
import com.iratunnel.app.IraTunnelApplication
import io.nekohasekai.libbox.BridgeOptions
import io.nekohasekai.libbox.BridgeSession
import io.nekohasekai.libbox.ConnectionOwner
import io.nekohasekai.libbox.InterfaceUpdateListener
import io.nekohasekai.libbox.Libbox
import io.nekohasekai.libbox.LocalDNSTransport
import io.nekohasekai.libbox.NeighborUpdateListener
import io.nekohasekai.libbox.NetworkInterfaceIterator
import io.nekohasekai.libbox.Notification
import io.nekohasekai.libbox.PlatformInterface
import io.nekohasekai.libbox.PlatformUser
import io.nekohasekai.libbox.ShellSession
import io.nekohasekai.libbox.StringIterator
import io.nekohasekai.libbox.TunOptions
import io.nekohasekai.libbox.WIFIState
import java.net.Inet6Address
import java.net.InetSocketAddress
import java.net.InterfaceAddress
import java.net.NetworkInterface
import io.nekohasekai.libbox.NetworkInterface as LibboxNetworkInterface

abstract class IraPlatformInterface : PlatformInterface {

    override fun localDNSTransport(): LocalDNSTransport = LocalDnsResolver

    override fun usePlatformAutoDetectInterfaceControl(): Boolean = true

    override fun underNetworkExtension(): Boolean = false

    override fun includeAllNetworks(): Boolean = false

    override fun clearDNSCache() = Unit

    override fun registerMyInterface(name: String?) = Unit

    override fun startDefaultInterfaceMonitor(listener: InterfaceUpdateListener) {
        DefaultNetworkMonitor.setListener(listener)
    }

    override fun closeDefaultInterfaceMonitor(listener: InterfaceUpdateListener) {
        DefaultNetworkMonitor.setListener(null)
    }

    override fun findConnectionOwner(
        ipProtocol: Int,
        sourceAddress: String,
        sourcePort: Int,
        destinationAddress: String,
        destinationPort: Int
    ): ConnectionOwner {
        val app = IraTunnelApplication.instance
        val owner = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val uid = app.connectivity.getConnectionOwnerUid(
                ipProtocol,
                InetSocketAddress(sourceAddress, sourcePort),
                InetSocketAddress(destinationAddress, destinationPort)
            )
            if (uid == Process.INVALID_UID) error("android: connection owner not found")
            ConnectionOwner().apply { userId = uid }
        } else {
            Libbox.findConnectionOwner(ipProtocol, sourceAddress, sourcePort, destinationAddress, destinationPort)
        }
        val pkgs = app.packageManager.getPackagesForUid(owner.userId)?.toList().orEmpty()
        owner.userName = pkgs.firstOrNull().orEmpty()
        owner.setAndroidPackageNames(StringArrayIterator(pkgs.iterator()))
        return owner
    }

    override fun getInterfaces(): NetworkInterfaceIterator {
        val app = IraTunnelApplication.instance
        val networks = app.connectivity.allNetworks
        val sysIfaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
        val result = mutableListOf<LibboxNetworkInterface>()

        for (network in networks) {
            val linkProps = app.connectivity.getLinkProperties(network) ?: continue
            val caps = app.connectivity.getNetworkCapabilities(network) ?: continue
            val ifaceName = linkProps.interfaceName ?: continue
            val sysIface = sysIfaces.find { it.name == ifaceName } ?: continue

            val boxIface = LibboxNetworkInterface().apply {
                name = ifaceName
                index = sysIface.index
                mtu = sysIface.mtu
                addresses = StringArrayIterator(sysIface.interfaceAddresses.map { it.toCidr() }.iterator())
                dnsServer = StringArrayIterator(linkProps.dnsServers.mapNotNull { it.hostAddress }.iterator())
                gateway = StringArrayIterator(
                    linkProps.routes
                        .filter { it.destination.prefixLength == 0 }
                        .mapNotNull { it.gateway }
                        .filterNot { it.isAnyLocalAddress }
                        .mapNotNull { it.hostAddress }
                        .iterator()
                )
                metered = !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
                type = when {
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> Libbox.InterfaceTypeWIFI
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> Libbox.InterfaceTypeCellular
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> Libbox.InterfaceTypeEthernet
                    else -> Libbox.InterfaceTypeOther
                }
                flags = runCatching { sysIface.nativeFlags }.getOrDefault(0)
            }
            result.add(boxIface)
        }
        return InterfaceArrayIterator(result.iterator())
    }

    @Suppress("DEPRECATION")
    override fun readWIFIState(): WIFIState? {
        val info = runCatching { IraTunnelApplication.instance.wifiManager.connectionInfo }.getOrNull()
            ?: return null
        var ssid = info.ssid ?: ""
        if (ssid == "<unknown ssid>") ssid = ""
        if (ssid.startsWith("\"") && ssid.endsWith("\"") && ssid.length >= 2) {
            ssid = ssid.substring(1, ssid.length - 1)
        }
        return WIFIState(ssid, info.bssid ?: "")
    }

    override fun sendNotification(notification: Notification) = Unit
    override fun cancelNotification(identifier: String, typeID: Int) = Unit
    override fun startNeighborMonitor(listener: NeighborUpdateListener?) = Unit
    override fun closeNeighborMonitor(listener: NeighborUpdateListener?) = Unit
    override fun usePlatformShell(): Boolean = false
    override fun checkPlatformShell() = error("Shell non requis")
    override fun openShellSession(
        user: PlatformUser?,
        command: String?,
        environ: StringIterator?,
        term: String?,
        rows: Int,
        cols: Int
    ): ShellSession = error("Shell non pris en charge")
    override fun lookupUser(username: String?): PlatformUser = error("lookupUser non pris en charge")
    override fun lookupSFTPServer(): String = error("SFTP non pris en charge")
    override fun readSystemSSHHostKey(): String = error("SSH non pris en charge")
    override fun tailscaleHostname(): String = "${Build.MANUFACTURER}-${Build.MODEL}"
    override fun usePlatformBridge(): Boolean = false
    override fun createBridge(options: BridgeOptions?): BridgeSession = error("Bridge non requis")

    private fun InterfaceAddress.toCidr(): String = if (address is Inet6Address) {
        "${Inet6Address.getByAddress(address.address).hostAddress}/$networkPrefixLength"
    } else {
        "${address.hostAddress}/$networkPrefixLength"
    }

    private val NetworkInterface.nativeFlags: Int
        @SuppressLint("SoonBlockedPrivateApi")
        get() = NetworkInterface::class.java.getDeclaredMethod("getFlags").invoke(this) as Int

    class StringArrayIterator(private val iterator: Iterator<String>) : StringIterator {
        override fun len(): Int = 0
        override fun hasNext(): Boolean = iterator.hasNext()
        override fun next(): String = iterator.next()
    }

    private class InterfaceArrayIterator(
        private val iterator: Iterator<LibboxNetworkInterface>
    ) : NetworkInterfaceIterator {
        override fun hasNext(): Boolean = iterator.hasNext()
        override fun next(): LibboxNetworkInterface = iterator.next()
    }
}

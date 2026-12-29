package com.iratunnel.app.vpn

import android.net.DnsResolver
import android.os.Build
import android.os.CancellationSignal
import android.system.ErrnoException
import androidx.annotation.RequiresApi
import io.nekohasekai.libbox.ExchangeContext
import io.nekohasekai.libbox.LocalDNSTransport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.runBlocking
import java.net.InetAddress
import java.util.concurrent.CancellationException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.coroutines.suspendCoroutine

object LocalDnsResolver : LocalDNSTransport {

    override fun raw(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

    @RequiresApi(Build.VERSION_CODES.Q)
    override fun exchange(ctx: ExchangeContext, message: ByteArray) {
        val network = DefaultNetworkMonitor.getPhysicalNetwork()
        if (network == null) {
            EngineController.appendLog("DNS local : aucune interface physique disponible.")
            ctx.errorCode(2)
            return
        }
        runBlocking<Unit> {
            runCatching {
                suspendCoroutine<Unit> { continuation ->
                    val signal = CancellationSignal()
                    ctx.onCancel {
                        signal.cancel()
                        runCatching { continuation.resumeWithException(CancellationException()) }
                    }
                    val callback = object : DnsResolver.Callback<ByteArray> {
                        override fun onAnswer(answer: ByteArray, rcode: Int) {
                            if (rcode == 0) ctx.rawSuccess(answer) else ctx.errorCode(rcode)
                            runCatching { continuation.resume(Unit) }
                        }

                        override fun onError(error: DnsResolver.DnsException) {
                            val cause = error.cause
                            if (cause is ErrnoException) {
                                ctx.errnoCode(cause.errno)
                            } else {
                                ctx.errorCode(2)
                            }
                            runCatching { continuation.resume(Unit) }
                        }
                    }
                    // Flags = 0 pour autoriser les nouvelles tentatives DNS sur réseau mobile (4G/4.5G)
                    DnsResolver.getInstance().rawQuery(
                        network,
                        message,
                        0,
                        Dispatchers.IO.asExecutor(),
                        signal,
                        callback
                    )
                }
            }.onFailure { err ->
                if (err !is CancellationException) {
                    ctx.errorCode(2)
                }
            }
        }
    }

    override fun lookup(ctx: ExchangeContext, networkType: String, domain: String) {
        val network = DefaultNetworkMonitor.getPhysicalNetwork()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && network != null) {
            runBlocking<Unit> {
                runCatching {
                    suspendCoroutine<Unit> { continuation ->
                        val signal = CancellationSignal()
                        ctx.onCancel {
                            signal.cancel()
                            runCatching { continuation.resumeWithException(CancellationException()) }
                        }
                        val callback = object : DnsResolver.Callback<Collection<InetAddress>> {
                            override fun onAnswer(answer: Collection<InetAddress>, rcode: Int) {
                                if (rcode == 0 && answer.isNotEmpty()) {
                                    ctx.success(answer.mapNotNull { it.hostAddress }.joinToString("\n"))
                                } else {
                                    fallbackLookup(ctx, network, domain, rcode.takeIf { it != 0 } ?: 3)
                                }
                                runCatching { continuation.resume(Unit) }
                            }

                            override fun onError(error: DnsResolver.DnsException) {
                                val cause = error.cause
                                if (cause is ErrnoException) {
                                    fallbackLookup(ctx, network, domain, null, cause.errno)
                                } else {
                                    fallbackLookup(ctx, network, domain, 2)
                                }
                                runCatching { continuation.resume(Unit) }
                            }
                        }
                        val qType = when {
                            networkType.endsWith("4") -> DnsResolver.TYPE_A
                            networkType.endsWith("6") -> DnsResolver.TYPE_AAAA
                            else -> null
                        }
                        if (qType != null) {
                            DnsResolver.getInstance().query(
                                network,
                                domain,
                                qType,
                                0,
                                Dispatchers.IO.asExecutor(),
                                signal,
                                callback
                            )
                        } else {
                            DnsResolver.getInstance().query(
                                network,
                                domain,
                                0,
                                Dispatchers.IO.asExecutor(),
                                signal,
                                callback
                            )
                        }
                    }
                }.onFailure { err ->
                    if (err !is CancellationException) {
                        fallbackLookup(ctx, network, domain, 2)
                    }
                }
            }
        } else {
            fallbackLookup(ctx, network, domain, 3)
        }
    }

    private fun fallbackLookup(
        ctx: ExchangeContext,
        network: android.net.Network?,
        domain: String,
        fallbackRcode: Int?,
        errno: Int? = null
    ) {
        val resolved = runCatching {
            val addrs = if (network != null) {
                network.getAllByName(domain)
            } else {
                InetAddress.getAllByName(domain)
            }
            addrs.mapNotNull { it.hostAddress }
        }.getOrNull()

        if (!resolved.isNullOrEmpty()) {
            ctx.success(resolved.joinToString("\n"))
        } else if (errno != null) {
            ctx.errnoCode(errno)
        } else {
            ctx.errorCode(fallbackRcode ?: 2)
        }
    }
}

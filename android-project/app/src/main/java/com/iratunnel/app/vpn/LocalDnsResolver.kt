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
        val network = DefaultNetworkMonitor.defaultNetwork ?: error("Aucune interface réseau active.")
        runBlocking<Unit> {
            suspendCoroutine<Unit> { continuation ->
                val signal = CancellationSignal()
                ctx.onCancel {
                    signal.cancel()
                    if (continuation.context.let { true }) {
                        runCatching { continuation.resumeWithException(CancellationException()) }
                    }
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
                            runCatching { continuation.resume(Unit) }
                        } else {
                            runCatching { continuation.resumeWithException(error) }
                        }
                    }
                }
                DnsResolver.getInstance().rawQuery(
                    network,
                    message,
                    DnsResolver.FLAG_NO_RETRY,
                    Dispatchers.IO.asExecutor(),
                    signal,
                    callback
                )
            }
        }
    }

    override fun lookup(ctx: ExchangeContext, networkType: String, domain: String) {
        val network = DefaultNetworkMonitor.defaultNetwork
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && network != null) {
            runBlocking<Unit> {
                suspendCoroutine<Unit> { continuation ->
                    val signal = CancellationSignal()
                    ctx.onCancel {
                        signal.cancel()
                        runCatching { continuation.resumeWithException(CancellationException()) }
                    }
                    val callback = object : DnsResolver.Callback<Collection<InetAddress>> {
                        override fun onAnswer(answer: Collection<InetAddress>, rcode: Int) {
                            if (rcode == 0) {
                                ctx.success(answer.mapNotNull { it.hostAddress }.joinToString("\n"))
                            } else {
                                ctx.errorCode(rcode)
                            }
                            runCatching { continuation.resume(Unit) }
                        }

                        override fun onError(error: DnsResolver.DnsException) {
                            val cause = error.cause
                            if (cause is ErrnoException) {
                                ctx.errnoCode(cause.errno)
                                runCatching { continuation.resume(Unit) }
                            } else {
                                runCatching { continuation.resumeWithException(error) }
                            }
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
                            DnsResolver.FLAG_NO_RETRY,
                            Dispatchers.IO.asExecutor(),
                            signal,
                            callback
                        )
                    } else {
                        DnsResolver.getInstance().query(
                            network,
                            domain,
                            DnsResolver.FLAG_NO_RETRY,
                            Dispatchers.IO.asExecutor(),
                            signal,
                            callback
                        )
                    }
                }
            }
        } else {
            runCatching {
                val addrs = if (network != null) {
                    network.getAllByName(domain)
                } else {
                    InetAddress.getAllByName(domain)
                }
                ctx.success(addrs.mapNotNull { it.hostAddress }.joinToString("\n"))
            }.onFailure {
                ctx.errorCode(3)
            }
        }
    }
}

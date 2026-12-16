// Copyright (C) 2026 Omega Z Contributors
// SPDX-License-Identifier: GPL-3.0-or-later

package com.omegaz.linux.container

import android.content.Context
import android.net.ConnectivityManager
import java.io.File
import java.net.Inet4Address
import java.net.InetAddress

/**
 * Resolves the active Android network's DNS servers and writes an Arch-compatible
 * `/etc/resolv.conf` so `pacman`, `curl`, and desktop browsers work reliably inside PRoot.
 */
object HostDns {
    private val FALLBACK_DNS = listOf("8.8.8.8", "1.1.1.1")

    fun refresh(context: Context, target: File): File {
        target.parentFile?.mkdirs()
        val servers = activeDnsAddresses(context)
        target.writeText(formatResolvConf(servers))
        return target
    }

    fun formatResolvConf(addresses: List<String>): String {
        val chosen = addresses.filter { it.isNotBlank() }.distinct().ifEmpty { FALLBACK_DNS }
        return buildString {
            appendLine("# Generated automatically by Omega Z from Android ConnectivityManager")
            chosen.forEach { appendLine("nameserver $it") }
            appendLine("options ndots:0")
        }
    }

    private fun activeDnsAddresses(context: Context): List<String> = runCatching {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return FALLBACK_DNS
        val network = cm.activeNetwork ?: return FALLBACK_DNS
        val props = cm.getLinkProperties(network) ?: return FALLBACK_DNS
        prioritizeIpv4First(props.dnsServers)
    }.getOrDefault(FALLBACK_DNS)

    internal fun prioritizeIpv4First(servers: List<InetAddress>): List<String> {
        if (servers.isEmpty()) return FALLBACK_DNS
        val v4 = servers.filterIsInstance<Inet4Address>().mapNotNull { it.hostAddress }
        val others = servers.filterNot { it is Inet4Address }.mapNotNull { it.hostAddress }
        return (v4 + others).ifEmpty { FALLBACK_DNS }
    }
}

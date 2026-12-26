package com.screentime.firetv.util

import java.net.Inet4Address
import java.net.NetworkInterface

object NetworkUtils {
    /**
     * Returns the Fire TV Stick's active LAN IPv4 address (e.g. 192.168.1.42).
     * Prefers wlan0/eth0 private IPv4 addresses over loopback or virtual interfaces.
     */
    fun getLocalIpAddress(): String {
        return try {
            val interfaces = NetworkInterface.getNetworkInterfaces()?.toList() ?: return ""
            val candidates = mutableListOf<Pair<Int, String>>()

            for (ni in interfaces) {
                if (!ni.isUp || ni.isLoopback || ni.isVirtual) continue
                val name = ni.name.lowercase()
                for (addr in ni.inetAddresses) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress && !addr.isLinkLocalAddress) {
                        val ip = addr.hostAddress ?: continue
                        val priority = when {
                            name.startsWith("wlan") -> 1
                            name.startsWith("eth") -> 2
                            ip.startsWith("192.168.") -> 3
                            ip.startsWith("10.") -> 4
                            ip.startsWith("172.") -> 5
                            else -> 6
                        }
                        candidates.add(priority to ip)
                    }
                }
            }
            candidates.minByOrNull { it.first }?.second ?: ""
        } catch (_: Exception) {
            ""
        }
    }
}

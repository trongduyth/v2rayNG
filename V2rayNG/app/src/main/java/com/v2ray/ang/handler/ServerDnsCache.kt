package com.v2ray.ang.handler

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import com.v2ray.ang.AngApplication
import com.v2ray.ang.AppConfig
import com.v2ray.ang.util.HttpUtil
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.util.Utils
import java.net.Inet6Address
import java.net.InetAddress
import kotlin.concurrent.thread

/**
 * Remembers server domain -> IP resolved over Wi-Fi, for use on 4G where the carrier DNS
 * cannot resolve the server domain.
 *
 * - Wi-Fi present: resolve through the Wi-Fi network and save the result.
 * - Wi-Fi absent (4G): use the saved IP first; resolve live only if nothing is saved.
 */
object ServerDnsCache {
    private const val KEY_PREFIX = "server_dns_cache_"

    fun resolve(host: String, ipv6Preferred: Boolean = false): List<String>? {
        if (Utils.isPureIpAddress(host)) return null

        val wifi = findWifiNetwork()
        if (wifi != null) {
            lookup(host, ipv6Preferred) { wifi.getAllByName(it) }?.let {
                save(host, it)
                return it
            }
        }

        val cached = load(host)
        if (wifi == null && cached != null) {
            LogUtil.i(AppConfig.TAG, "DNS cache: $host -> ${cached.joinToString()} (saved on Wi-Fi)")
            return cached
        }

        return lookup(host, ipv6Preferred) { InetAddress.getAllByName(it) } ?: cached
    }

    /** Resolve every saved server domain over Wi-Fi each time Wi-Fi connects. */
    fun startWifiWatcher(context: Context) {
        try {
            val cm = context.getSystemService(ConnectivityManager::class.java) ?: return
            val request = NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            cm.registerNetworkCallback(request, object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    thread(name = "server-dns-cache") { refreshAll(network) }
                }
            })
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "DNS cache: cannot watch Wi-Fi", e)
        }
    }

    private fun refreshAll(network: Network) {
        val preferIpv6 = MmkvManager.decodeSettingsBool(AppConfig.PREF_PREFER_IPV6) == true
        val hosts = MmkvManager.decodeAllServerList()
            .mapNotNull { MmkvManager.decodeServerConfig(it)?.server }
            .filter { it.isNotBlank() && !Utils.isPureIpAddress(it) }
            .map { HttpUtil.toIdnDomain(it) }
            .distinct()
        for (host in hosts) {
            lookup(host, preferIpv6) { network.getAllByName(it) }?.let { save(host, it) }
        }
    }

    private fun findWifiNetwork(): Network? {
        return try {
            val cm = AngApplication.application.getSystemService(ConnectivityManager::class.java) ?: return null
            @Suppress("DEPRECATION")
            cm.allNetworks.firstOrNull { n ->
                val caps = cm.getNetworkCapabilities(n) ?: return@firstOrNull false
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                        && !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
                        && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun lookup(host: String, ipv6Preferred: Boolean, resolver: (String) -> Array<InetAddress>): List<String>? {
        return try {
            val addresses = resolver(host)
            val sorted = if (ipv6Preferred) {
                addresses.sortedWith(compareByDescending { it is Inet6Address })
            } else {
                addresses.sortedWith(compareBy { it is Inet6Address })
            }
            sorted.mapNotNull { it.hostAddress }.takeIf { it.isNotEmpty() }
        } catch (e: Exception) {
            LogUtil.w(AppConfig.TAG, "DNS cache: cannot resolve $host: ${e.message}")
            null
        }
    }

    private fun save(host: String, ips: List<String>) {
        MmkvManager.encodeSettings(KEY_PREFIX + host, ips.joinToString(","))
        LogUtil.i(AppConfig.TAG, "DNS cache: saved $host -> ${ips.joinToString()}")
    }

    private fun load(host: String): List<String>? {
        return MmkvManager.decodeSettingsString(KEY_PREFIX + host)
            ?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }
            ?.takeIf { it.isNotEmpty() }
    }
}

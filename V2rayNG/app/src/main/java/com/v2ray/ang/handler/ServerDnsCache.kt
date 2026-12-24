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
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread

/**
 * Resolves server domains for the core config and remembers the result.
 *
 * - Wi-Fi or 4G: ask that network's own DNS servers ([NetworkDnsResolver]) and save the result.
 * - No answer: system resolver on Wi-Fi, the saved IP on 4G.
 */
object ServerDnsCache {
    private const val KEY_PREFIX = "server_dns_cache_"

    /**
     * [dnsServers] are plain DNS servers just seen resolving the domain, which the core can keep asking
     * while it runs; empty when only the [ips] are known to work.
     */
    class Resolution(val ips: List<String>, val dnsServers: List<String> = emptyList())

    fun resolve(host: String, ipv6Preferred: Boolean = false): List<String>? =
        resolveWithServers(host, ipv6Preferred)?.ips

    fun resolveWithServers(host: String, ipv6Preferred: Boolean = false): Resolution? {
        if (Utils.isPureIpAddress(host)) return null

        val wifi = findNetwork(NetworkCapabilities.TRANSPORT_WIFI)
        // NetworkDnsResolver only asks for IPv4.
        if (!ipv6Preferred || wifi == null) {
            askNetworkDns(host, wifi)?.let {
                save(host, it.ips)
                // Addresses scoped to an interface (fe80::1%wlan0) mean nothing to the core.
                val servers = if (ipv6Preferred) emptyList() else it.servers.filter { server -> '%' !in server }
                return Resolution(it.ips, servers)
            }
        }
        if (wifi != null) {
            lookup(host, ipv6Preferred) { wifi.getAllByName(it) }?.let {
                save(host, it)
                return Resolution(it)
            }
        }

        val cached = load(host)
        if (wifi == null && cached != null) {
            LogUtil.i(AppConfig.TAG, "DNS cache: $host -> ${cached.joinToString()} (saved)")
            return Resolution(cached)
        }

        return (lookup(host, ipv6Preferred) { InetAddress.getAllByName(it) } ?: cached)?.let { Resolution(it) }
    }

    private const val TEST_REUSE_MS = 10_000L

    private class TestResult(val ip: String?, val atNanos: Long)

    private val testResults = ConcurrentHashMap<String, TestResult>()

    /**
     * First IP of [host] for delay tests, null when unknown or [host] is an IP already. A test batch asks for the
     * same few domains from many threads, so the result, failures included, is shared for a few seconds.
     */
    fun resolveForTest(host: String): String? {
        val domain = HttpUtil.toIdnDomain(host)
        return testResults.compute(domain) { _, last ->
            val fresh = last != null && System.nanoTime() - last.atNanos < TEST_REUSE_MS * 1_000_000
            if (fresh) {
                last
            } else {
                val preferIpv6 = MmkvManager.decodeSettingsBool(AppConfig.PREF_PREFER_IPV6) == true
                TestResult(resolve(domain, preferIpv6)?.firstOrNull(), System.nanoTime())
            }
        }?.ip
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

    private fun askNetworkDns(host: String, wifi: Network?): NetworkDnsResolver.Answer? {
        val network = wifi ?: findNetwork(NetworkCapabilities.TRANSPORT_CELLULAR) ?: return null
        val cm = AngApplication.application.getSystemService(ConnectivityManager::class.java) ?: return null
        return NetworkDnsResolver.lookup(cm, network, host, remember = wifi == null)
    }

    private fun findNetwork(transport: Int): Network? {
        return try {
            val cm = AngApplication.application.getSystemService(ConnectivityManager::class.java) ?: return null
            @Suppress("DEPRECATION")
            cm.allNetworks.firstOrNull { n ->
                val caps = cm.getNetworkCapabilities(n) ?: return@firstOrNull false
                caps.hasTransport(transport)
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

package com.v2ray.ang.handler

import android.net.ConnectivityManager
import android.net.Network
import com.v2ray.ang.AppConfig
import com.v2ray.ang.util.LogUtil
import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

/**
 * Resolves a server domain with the DNS servers handed out by the network that carries the traffic.
 *
 * On 4G some APNs drop public DNS (1.1.1.1, 8.8.8.8) and only answer on internal servers, which change with
 * every session and are not always all alive. So the servers assigned now are merged with the ones
 * seen before (newest first), all are asked at once and the first usable answer wins.
 */
internal object NetworkDnsResolver {
    private const val KEY_SERVERS = "carrier_dns_servers"
    private const val MAX_SERVERS = 6
    private const val DNS_PORT = 53
    private const val ROUNDS = 2
    private const val ROUND_TIMEOUT_MS = 1500L
    private const val TOTAL_TIMEOUT_MS = ROUNDS * ROUND_TIMEOUT_MS + 500L
    private const val HEADER_SIZE = 12
    private const val TYPE_A = 1
    private const val CLASS_IN = 1

    /** [ips] of a domain and the [servers] asked for them, at least one of which answered. */
    class Answer(val ips: List<String>, val servers: List<String>)

    /**
     * IPv4 addresses of [host], or null when no DNS server of [network] answered in time.
     * [remember] merges in the servers seen in earlier sessions, for networks that rotate them (4G).
     */
    fun lookup(cm: ConnectivityManager, network: Network, host: String, remember: Boolean): Answer? {
        val servers = currentServers(cm, network, remember)
        if (servers.isEmpty()) return null
        // Own thread: the core is started from the service main thread, where sockets are not allowed.
        val result = AtomicReference<List<String>?>()
        thread(name = "network-dns") {
            try {
                result.set(query(network, servers, host))
            } catch (e: Exception) {
                LogUtil.w(AppConfig.TAG, "Network DNS: query for $host failed", e)
            }
        }.join(TOTAL_TIMEOUT_MS)
        val ips = result.get()
        if (ips == null) LogUtil.w(AppConfig.TAG, "Network DNS: no answer for $host from ${servers.joinToString()}")
        return ips?.let { Answer(it, servers) }
    }

    private fun currentServers(cm: ConnectivityManager, network: Network, remember: Boolean): List<String> {
        val assigned = cm.getLinkProperties(network)?.dnsServers.orEmpty().mapNotNull { it.hostAddress }
        if (!remember) return assigned
        val saved = MmkvManager.decodeSettingsString(KEY_SERVERS).orEmpty().split(",")
        val merged = mergeServers(assigned, saved)
        if (merged != saved) MmkvManager.encodeSettings(KEY_SERVERS, merged.joinToString(","))
        return merged
    }

    internal fun mergeServers(assigned: List<String>, saved: List<String>): List<String> =
        (assigned + saved).filter { it.isNotBlank() }.distinct().take(MAX_SERVERS)

    private fun query(network: Network, servers: List<String>, host: String): List<String>? {
        val id = SecureRandom().nextInt(0x10000)
        val request = buildQuery(id, host) ?: return null
        // Entries are IP literals, so getByName does not look anything up. A remembered IPv6 entry scoped to an
        // interface that no longer exists throws; it must not spoil the other servers.
        val addresses = servers.mapNotNull { runCatching { InetAddress.getByName(it) }.getOrNull() }
        if (addresses.isEmpty()) return null
        DatagramSocket().use { socket ->
            network.bindSocket(socket)
            val buffer = ByteArray(1500)
            repeat(ROUNDS) {
                for (address in addresses) {
                    try {
                        socket.send(DatagramPacket(request, request.size, address, DNS_PORT))
                    } catch (e: Exception) {
                        LogUtil.w(AppConfig.TAG, "Network DNS: cannot reach ${address.hostAddress}", e)
                    }
                }
                val deadline = System.nanoTime() + ROUND_TIMEOUT_MS * 1_000_000
                while (true) {
                    val leftMs = (deadline - System.nanoTime()) / 1_000_000
                    if (leftMs <= 0) break
                    socket.soTimeout = leftMs.toInt()
                    val packet = DatagramPacket(buffer, buffer.size)
                    try {
                        socket.receive(packet)
                    } catch (_: SocketTimeoutException) {
                        break
                    }
                    if (packet.port != DNS_PORT || packet.address !in addresses) continue
                    // A refusal or an empty answer from one server must not hide a good one from another.
                    val ips = parseIpv4Answers(buffer, packet.length, id)
                    if (ips.isNotEmpty()) {
                        LogUtil.i(AppConfig.TAG, "Network DNS: $host -> ${ips.joinToString()} (${packet.address.hostAddress})")
                        return ips
                    }
                }
            }
        }
        return null
    }

    /** A-record query with recursion desired; null when [host] is not a valid DNS name. */
    internal fun buildQuery(id: Int, host: String): ByteArray? {
        val labels = host.trimEnd('.').split('.').map { it.toByteArray(Charsets.US_ASCII) }
        if (labels.any { it.isEmpty() || it.size > 63 }) return null
        val out = ByteArrayOutputStream()
        fun putShort(value: Int) {
            out.write(value shr 8 and 0xFF)
            out.write(value and 0xFF)
        }
        putShort(id)
        putShort(0x0100) // recursion desired
        putShort(1) // one question
        repeat(3) { putShort(0) }
        for (label in labels) {
            out.write(label.size)
            out.write(label, 0, label.size)
        }
        out.write(0)
        putShort(TYPE_A)
        putShort(CLASS_IN)
        return out.toByteArray()
    }

    /** Usable A records of the reply to query [id]; empty for errors and malformed packets. */
    internal fun parseIpv4Answers(data: ByteArray, length: Int, id: Int): List<String> {
        if (length < HEADER_SIZE || length > data.size) return emptyList()
        fun byteAt(pos: Int): Int {
            if (pos >= length) throw IndexOutOfBoundsException("DNS reply cut at $pos")
            return data[pos].toInt() and 0xFF
        }
        fun shortAt(pos: Int) = (byteAt(pos) shl 8) or byteAt(pos + 1)
        fun skipName(start: Int): Int {
            var pos = start
            while (true) {
                val size = byteAt(pos)
                if (size == 0) return pos + 1
                if (size and 0xC0 == 0xC0) return pos + 2
                pos += size + 1
            }
        }

        return try {
            val isReply = byteAt(2) and 0x80 != 0
            val errorCode = byteAt(3) and 0x0F
            if (shortAt(0) != id || !isReply || errorCode != 0) return emptyList()
            var pos = HEADER_SIZE
            repeat(shortAt(4)) { pos = skipName(pos) + 4 }
            val ips = mutableListOf<String>()
            repeat(shortAt(6)) {
                pos = skipName(pos)
                val type = shortAt(pos)
                val size = shortAt(pos + 8)
                pos += 10
                if (type == TYPE_A && size == 4) {
                    val first = byteAt(pos)
                    // 0.x and 127.x are what blocking DNS servers answer.
                    if (first != 0 && first != 127) ips += (0..3).joinToString(".") { byteAt(pos + it).toString() }
                }
                pos += size
            }
            ips.distinct()
        } catch (_: IndexOutOfBoundsException) {
            emptyList()
        }
    }
}

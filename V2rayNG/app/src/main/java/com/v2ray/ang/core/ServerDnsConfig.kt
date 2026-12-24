package com.v2ray.ang.core

import com.v2ray.ang.AppConfig
import com.v2ray.ang.dto.V2rayConfig
import com.v2ray.ang.enums.EConfigType

/**
 * Lets the core resolve the proxy server domains itself, again each time their TTL runs out, so a DDNS
 * change is followed without restarting the core.
 */
internal object ServerDnsConfig {
    private const val QUERY_TIMEOUT_MS = 2000

    /**
     * An expired answer is still used this long while it is refreshed in the background, so a short carrier
     * DNS outage does not break new connections. Bounded: every server has its own cache, and one that died
     * would otherwise keep offering the old IP after a DDNS change.
     */
    private const val STALE_SECONDS = 300

    /** Resolve [domains] only through [dnsServers], asked directly (never through the proxy). */
    fun install(config: V2rayConfig, domains: List<String>, dnsServers: List<String>) {
        val dns = config.dns ?: return
        if (domains.isEmpty() || dnsServers.isEmpty()) return

        // Same tag and rules on every entry: with parallel queries the core races them as one group.
        val entries = dnsServers.mapIndexed { index, address ->
            V2rayConfig.DnsBean.ServersBean(
                address = address,
                port = 53,
                domains = domains.map { "full:${it.lowercase()}" },
                skipFallback = true,
                // Stop here: the remaining servers may be reached through the proxy, which needs this answer first.
                finalQuery = if (index == dnsServers.lastIndex) true else null,
                tag = AppConfig.TAG_SERVER_DNS,
                queryStrategy = "UseIPv4",
                timeoutMs = QUERY_TIMEOUT_MS,
                serveStale = true,
                serveExpiredTTL = STALE_SECONDS,
            )
        }
        dns.servers = ArrayList<Any>(entries).apply { addAll(dns.servers.orEmpty()) }
        if (entries.size > 1) dns.enableParallelQuery = true

        // First, so that no user rule can send these queries into the proxy.
        config.routing.rules.add(
            0,
            V2rayConfig.RoutingBean.RulesBean(
                inboundTag = listOf(AppConfig.TAG_SERVER_DNS),
                outboundTag = AppConfig.TAG_DIRECT,
            )
        )
    }

    /**
     * Dial [ip] instead of [domain]. Used for delay tests, where the core drops the whole DNS section.
     * Without TLS the core takes a missing Host from the address, so the domain is kept there.
     */
    fun replaceAddress(outbound: V2rayConfig.OutboundBean, domain: String, ip: String) {
        if (outbound.protocol.equals(EConfigType.WIREGUARD.name, true)) {
            val peer = outbound.settings?.peers?.firstOrNull() ?: return
            val literal = if (':' in ip) "[$ip]" else ip
            peer.endpoint = literal + ":" + peer.endpoint.substringAfterLast(":")
            return
        }
        outbound.settings?.address = ip
        val stream = outbound.streamSettings ?: return
        if (stream.security == AppConfig.TLS || stream.security == AppConfig.REALITY) return
        stream.wsSettings?.let { if (it.host.isNullOrEmpty()) it.host = domain }
        stream.httpupgradeSettings?.let { if (it.host.isNullOrEmpty()) it.host = domain }
        stream.xhttpSettings?.let { if (it.host.isNullOrEmpty()) it.host = domain }
        stream.grpcSettings?.let { if (it.authority.isNullOrEmpty()) it.authority = domain }
    }
}

package com.v2ray.ang.core

import com.v2ray.ang.dto.V2rayConfig
import com.v2ray.ang.util.JsonUtil
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class ServerDnsConfigTest {
    private fun config() = JsonUtil.fromJson(
        """{"log":{},"inbounds":[],"outbounds":[],
            "dns":{"servers":["1.1.1.1"],"hosts":{}},
            "routing":{"domainStrategy":"AsIs","rules":[{"port":"0-65535","outboundTag":"proxy"}]}}""",
        V2rayConfig::class.java,
    )!!

    @Test
    fun `carrier servers come first, stop the lookup and go direct`() {
        val config = config()
        ServerDnsConfig.install(config, listOf("MyServer.example.net"), listOf("10.0.0.1", "10.0.0.2"))

        val servers = config.dns!!.servers!!
        val live = servers.take(2).map { it as V2rayConfig.DnsBean.ServersBean }
        assertEquals(listOf("10.0.0.1", "10.0.0.2"), live.map { it.address })
        assertEquals(listOf(null, true), live.map { it.finalQuery })
        assertEquals(setOf(listOf("full:myserver.example.net")), live.map { it.domains }.toSet())
        // Stale answers must stay time-limited (0 would mean forever).
        assertEquals(setOf(true to 300), live.map { it.serveStale to it.serveExpiredTTL }.toSet())
        assertEquals("1.1.1.1", servers.last())
        assertEquals(true, config.dns!!.enableParallelQuery)

        val rule = config.routing.rules.first()
        assertEquals(live.map { it.tag }.distinct(), rule.inboundTag)
        assertEquals("direct", rule.outboundTag)
    }

    @Test
    fun `delay test dials the IP and keeps the domain as Host`() {
        fun outbound(security: String?) = V2rayConfig.OutboundBean(
            protocol = "vless",
            settings = V2rayConfig.OutboundBean.OutSettingsBean(address = "a.net", port = 80),
            streamSettings = V2rayConfig.OutboundBean.StreamSettingsBean(
                security = security,
                wsSettings = V2rayConfig.OutboundBean.StreamSettingsBean.WsSettingsBean(host = ""),
            ),
        )

        val plain = outbound(null)
        ServerDnsConfig.replaceAddress(plain, "a.net", "1.2.3.4")
        assertEquals("1.2.3.4", plain.getServerAddress())
        assertEquals("a.net", plain.streamSettings!!.wsSettings!!.host)

        // With TLS the core uses serverName instead.
        val tls = outbound("tls")
        ServerDnsConfig.replaceAddress(tls, "a.net", "1.2.3.4")
        assertEquals("", tls.streamSettings!!.wsSettings!!.host)
    }

    @Test
    fun `delay test keeps the WireGuard port`() {
        val peer = V2rayConfig.OutboundBean.OutSettingsBean.WireGuardBean(endpoint = "a.net:51820")
        val outbound = V2rayConfig.OutboundBean(
            protocol = "wireguard",
            settings = V2rayConfig.OutboundBean.OutSettingsBean(peers = listOf(peer)),
        )
        ServerDnsConfig.replaceAddress(outbound, "a.net", "2001:db8::1")
        assertEquals("[2001:db8::1]:51820", peer.endpoint)
    }

    @Test
    fun `nothing changes without usable servers`() {
        val config = config()
        ServerDnsConfig.install(config, listOf("a.net"), emptyList())
        assertEquals(1, config.dns!!.servers!!.size)
        assertEquals(1, config.routing.rules.size)
        assertNull(config.dns!!.enableParallelQuery)
    }
}

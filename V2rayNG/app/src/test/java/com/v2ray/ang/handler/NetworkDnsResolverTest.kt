package com.v2ray.ang.handler

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class NetworkDnsResolverTest {
    private val id = 0x1234
    private val query = NetworkDnsResolver.buildQuery(id, "a.ddns.net")!!

    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }

    private fun reply(answers: Int, body: ByteArray, flags: Int = 0x80): ByteArray {
        val header = query.copyOf()
        header[2] = 0x81.toByte()
        header[3] = flags.toByte()
        header[7] = answers.toByte()
        return header + body
    }

    private fun parse(data: ByteArray, expectedId: Int = id) =
        NetworkDnsResolver.parseIpv4Answers(data, data.size, expectedId)

    private val aRecord = bytes(0xC0, 12, 0, 1, 0, 1, 0, 0, 0, 60, 0, 4, 183, 80, 186, 3)

    @Test
    fun `query encodes the name as labels`() {
        val expected = bytes(0x12, 0x34, 1, 0, 0, 1, 0, 0, 0, 0, 0, 0, 1) + "a".toByteArray() +
            bytes(4) + "ddns".toByteArray() + bytes(3) + "net".toByteArray() + bytes(0, 0, 1, 0, 1)
        assertEquals(expected.toList(), query.toList())
        assertNull(NetworkDnsResolver.buildQuery(id, "a..net"))
    }

    @Test
    fun `reads A records after a CNAME`() {
        val cname = bytes(0xC0, 12, 0, 5, 0, 1, 0, 0, 0, 60, 0, 2, 0xC0, 12)
        assertEquals(listOf("183.80.186.3"), parse(reply(2, cname + aRecord)))
    }

    @Test
    fun `ignores errors, foreign ids, blocked and cut replies`() {
        assertEquals(emptyList<String>(), parse(reply(1, aRecord, flags = 0x83)))
        assertEquals(emptyList<String>(), parse(reply(1, aRecord), expectedId = 1))
        assertEquals(emptyList<String>(), parse(query))
        assertEquals(emptyList<String>(), parse(reply(1, aRecord.copyOf(12) + bytes(0, 0, 0, 0))))
        assertEquals(emptyList<String>(), parse(reply(1, aRecord.copyOf(14))))
    }

    @Test
    fun `assigned servers come first and the list is capped`() {
        val saved = listOf("10.0.0.1", "10.0.0.2", "10.0.0.3", "10.0.0.4", "10.0.0.5", "10.0.0.6")
        assertEquals(
            listOf("10.0.0.3", "10.0.0.9", "10.0.0.1", "10.0.0.2", "10.0.0.4", "10.0.0.5"),
            NetworkDnsResolver.mergeServers(listOf("10.0.0.3", "10.0.0.9"), saved),
        )
        assertEquals(emptyList<String>(), NetworkDnsResolver.mergeServers(emptyList(), listOf("")))
    }
}

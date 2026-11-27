package com.v2ray.ang.iprotator

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class IpPatternMatcherTest {

    private fun match(ip: String?, vararg patterns: String) = IpPatternMatcher.firstMatch(ip, patterns.toList())

    @Test
    fun defaultTargetsKeepLegacyListAndOrder() {
        val legacy = (
            "10.30;10.31;10.32;10.33;10.34;10.35;10.36;10.37;10.38;10.39;10.40;" +
                "10.41;10.42;10.43;10.44;10.45;10.46;10.47;10.48;10.49;10.50;" +
                "10.140;10.141;10.142;10.143;10.144;10.145;10.146;10.147;10.149;10.150;" +
                "10.110;10.111;10.112;10.113;10.114;10.115;10.116;10.117;10.118;10.119;10.120;10.121"
            ).split(';')
        assertEquals(43, IpPatternMatcher.DEFAULT_TARGETS.size)
        assertEquals(legacy, IpPatternMatcher.DEFAULT_TARGETS)
        assertTrue(IpPatternMatcher.DEFAULT_TARGETS.all { IpPatternMatcher.isValid(it) })
    }

    @Test
    fun twoOctetPrefixMatchesWholeOctetsOnly() {
        assertEquals("10.30", match("10.30.1.2", "10.30"))
        assertNull(match("10.300.1.2", "10.30"))
        assertNull(match("110.30.1.2", "10.30"))
        assertNull(match("10.3.1.2", "10.30"))
    }

    @Test
    fun oneAndThreeOctetPrefixes() {
        assertEquals("10", match("10.200.1.2", "10"))
        assertNull(match("100.1.1.1", "10"))
        assertEquals("10.30.1", match("10.30.1.9", "10.30.1"))
        assertNull(match("10.30.10.9", "10.30.1"))
    }

    @Test
    fun trailingDotIsPlainPrefix() {
        assertEquals("171.", match("171.5.6.7", "171."))
        assertNull(match("17.1.6.7", "171."))
        assertEquals("10.3.", match("10.3.4.5", "10.3."))
        assertNull(match("10.30.4.5", "10.3."))
    }

    @Test
    fun wildcardMatchesAnyOctet() {
        assertEquals("113.22.*", match("113.22.5.7", "113.22.*"))
        assertEquals("113.22.*", match("113.22.255.1", "113.22.*"))
        assertNull(match("113.220.1.1", "113.22.*"))
        assertNull(match("113.23.1.1", "113.22.*"))
        assertEquals("113.*.5.*", match("113.9.5.200", "113.*.5.*"))
        assertNull(match("113.9.6.200", "113.*.5.*"))
        assertEquals("10.*", match("10.1.2.3", "10.*"))
        assertEquals("*", match("8.8.8.8", "*"))
    }

    @Test
    fun fourOctetsMustBeExact() {
        assertEquals("27.72.10.5", match("27.72.10.5", "27.72.10.5"))
        assertNull(match("27.72.10.50", "27.72.10.5"))
        assertNull(match("127.72.10.5", "27.72.10.5"))
    }

    @Test
    fun firstMatchingPatternWinsInListOrder() {
        assertEquals("10.30", match("10.30.1.2", "8.8", "10.30", "10.*"))
        assertEquals("10.*", match("10.30.1.2", "8.8", "10.*", "10.30"))
        assertNull(match("1.2.3.4", "8.8", "10.30"))
        assertNull(match("1.2.3.4"))
    }

    @Test
    fun nullOrBlankIpNeverMatches() {
        assertNull(match(null, "10.30", "*"))
        assertNull(match("", "10.30", "*"))
        assertNull(match("   ", "10.30", "*"))
        assertFalse(IpPatternMatcher.matches(null, listOf("*")))
    }

    @Test
    fun matchesDelegatesToFirstMatch() {
        assertTrue(IpPatternMatcher.matches("10.45.0.1", IpPatternMatcher.DEFAULT_TARGETS))
        assertTrue(IpPatternMatcher.matches("10.149.0.1", IpPatternMatcher.DEFAULT_TARGETS))
        assertFalse(IpPatternMatcher.matches("10.148.0.1", IpPatternMatcher.DEFAULT_TARGETS))
        assertFalse(IpPatternMatcher.matches("10.51.0.1", IpPatternMatcher.DEFAULT_TARGETS))
    }

    @Test
    fun validPatterns() {
        listOf(
            "10", "10.30", "10.30.1", "27.72.10.5", "0.0.0.0", "255.255.255.255",
            "171.", "10.30.", "10.30.1.",
            "113.22.*", "*", "*.*.*.*", "113.*.5.*",
        ).forEach { assertTrue(IpPatternMatcher.isValid(it), it) }
    }

    @Test
    fun invalidPatterns() {
        listOf(
            "", " ", ".", "..", "10..30", ".10", "10.30..", "256.1", "10.300", "1.2.3.4.5", "1.2.3.4.",
            "113.*.", "*.", "1*", "10.3*", "a.b", "010.1", "10.30 ", " 10.30", "-1.2", "10,30", "1234",
        ).forEach { assertFalse(IpPatternMatcher.isValid(it), it) }
    }

    @Test
    fun parseSplitsTrimsAndDeduplicatesInOrder() {
        assertEquals(
            listOf("10.30", "10.31", "113.22.*", "171."),
            IpPatternMatcher.parse(" 10.30, 10.31;10.30\n113.22.*\t;; ,10.31 171. "),
        )
        assertEquals(emptyList<String>(), IpPatternMatcher.parse(""))
        assertEquals(emptyList<String>(), IpPatternMatcher.parse(" ;, \n"))
    }
}

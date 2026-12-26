package com.v2ray.ang.iprotator

/**
 * Target IP patterns: "10.30" = 10.30.x.x, "171." prefix, "113.22.*" wildcard, "27.72.10.5" exact.
 *
 * CONTRACT – implemented by the engine task.
 */
object IpPatternMatcher {
    /** Carrier ranges used by the original IpRotatorActivity, in the same order. */
    val DEFAULT_TARGETS: List<String> = buildList {
        for (octet in 30..50) add("10.$octet")
        for (octet in 140..147) add("10.$octet")
        add("10.149")
        add("10.150")
        for (octet in 110..121) add("10.$octet")
    }

    private val SEPARATORS = Regex("[,;\\s]+")

    /** Splits on comma, semicolon or whitespace; drops blanks; keeps order; removes duplicates. */
    fun parse(text: String): List<String> =
        text.split(SEPARATORS).map { it.trim() }.filter { it.isNotEmpty() }.distinct()

    /** Returns the first pattern matching [ip], or null. */
    fun firstMatch(ip: String?, patterns: List<String>): String? {
        if (ip.isNullOrBlank()) return null
        return patterns.firstOrNull { matchesPattern(ip, it) }
    }

    fun matches(ip: String?, patterns: List<String>): Boolean = firstMatch(ip, patterns) != null

    /** True when [pattern] is one of the supported forms with octets 0..255. */
    fun isValid(pattern: String): Boolean {
        if (pattern.isEmpty()) return false
        val trailingDot = pattern.endsWith('.')
        val octets = (if (trailingDot) pattern.dropLast(1) else pattern).split('.')
        if (octets.size !in 1..4) return false
        val hasWildcard = octets.any { it == "*" }
        // "a.b.c.d." can never prefix an IPv4 address, and "*" already covers a whole octet.
        if (trailingDot && (octets.size > 3 || hasWildcard)) return false
        return octets.all { it == "*" || isOctet(it) }
    }

    /** Same rules as the legacy IpRotatorActivity.matches(). */
    private fun matchesPattern(ip: String, pattern: String): Boolean = when {
        pattern.contains('*') -> {
            val regex = pattern.split('*').joinToString("\\d*") { Regex.escape(it) }
            ip.matches(Regex(regex)) || ip.matches(Regex("$regex(\\.\\d+)*"))
        }
        pattern.endsWith('.') -> ip.startsWith(pattern)
        // "10.30" means 10.30.x.x and must not match 10.300.x.x.
        pattern.split('.').size < 4 -> ip.startsWith("$pattern.")
        else -> ip == pattern
    }

    private fun isOctet(text: String): Boolean {
        if (text.isEmpty() || text.length > 3 || !text.all { it in '0'..'9' }) return false
        // Device addresses never carry leading zeros, so "010" could never match.
        if (text.length > 1 && text[0] == '0') return false
        return text.toInt() <= 255
    }
}

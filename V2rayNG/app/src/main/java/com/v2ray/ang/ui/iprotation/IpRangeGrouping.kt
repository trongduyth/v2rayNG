package com.v2ray.ang.ui.iprotation

/** A block of target patterns shown together on the IP ranges screen and in the Settings tab. */
internal sealed interface TargetGroup {
    val patterns: List<String>

    /**
     * Two-octet patterns "A.N" sharing [firstOctet] whose N runs from [start] to [end] in
     * ascending order, with at most one number ([missing]) left out. Holds at least two patterns.
     */
    data class Run(
        val firstOctet: Int,
        val start: Int,
        val end: Int,
        val missing: Int?,
        override val patterns: List<String>,
    ) : TargetGroup

    /** Every pattern that is not part of a [Run], in input order. */
    data class Other(override val patterns: List<String>) : TargetGroup
}

/** Canonical "A.N" with octets written without leading zeros. */
private val TWO_OCTET_PATTERN = Regex("""(0|[1-9]\d{0,2})\.(0|[1-9]\d{0,2})""")

private data class TwoOctets(val first: Int, val second: Int, val pattern: String)

private fun parseTwoOctets(pattern: String): TwoOctets? {
    val match = TWO_OCTET_PATTERN.matchEntire(pattern) ?: return null
    val first = match.groupValues[1].toInt()
    val second = match.groupValues[2].toInt()
    if (first > 255 || second > 255) return null
    return TwoOctets(first, second, pattern)
}

/**
 * Groups [targets] for display. Duplicates are ignored. Runs are sorted by first octet and then
 * by start; patterns inside a run are ascending. Everything else (prefixes, wildcards, exact IPs,
 * isolated two-octet patterns) ends up in one trailing [TargetGroup.Other] that keeps input order.
 */
internal fun groupTargets(targets: List<String>): List<TargetGroup> {
    val distinct = targets.distinct()
    val runs = mutableListOf<TargetGroup.Run>()

    distinct.mapNotNull(::parseTwoOctets)
        .groupBy { it.first }
        .toSortedMap()
        .forEach { (firstOctet, items) ->
            val sorted = items.sortedBy { it.second }
            var current = mutableListOf(sorted.first())
            var missing: Int? = null

            fun flush() {
                if (current.size >= 2) {
                    runs += TargetGroup.Run(
                        firstOctet = firstOctet,
                        start = current.first().second,
                        end = current.last().second,
                        missing = missing,
                        patterns = current.map { it.pattern },
                    )
                }
            }

            for (item in sorted.drop(1)) {
                val previous = current.last().second
                when {
                    item.second == previous + 1 -> current.add(item)
                    item.second == previous + 2 && missing == null -> {
                        missing = previous + 1
                        current.add(item)
                    }

                    else -> {
                        flush()
                        current = mutableListOf(item)
                        missing = null
                    }
                }
            }
            flush()
        }

    val inRuns = runs.flatMapTo(HashSet()) { it.patterns }
    val others = distinct.filterNot { it in inRuns }
    return if (others.isEmpty()) runs else runs + TargetGroup.Other(others)
}

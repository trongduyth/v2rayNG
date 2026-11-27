package com.v2ray.ang.ui.iprotation

import com.v2ray.ang.iprotator.IpPatternMatcher
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class IpRangeGroupingTest {

    private fun range(from: Int, to: Int, skip: Int? = null): List<String> =
        (from..to).filter { it != skip }.map { "10.$it" }

    @Test
    fun defaultTargetsInLegacyOrderFormThreeSortedRuns() {
        // Same order as the legacy IpRotatorActivity list: 10.30-50, 10.140-150 (no 148), 10.110-121.
        val targets = range(30, 50) + range(140, 150, skip = 148) + range(110, 121)

        val groups = groupTargets(targets)

        assertEquals(
            listOf(
                TargetGroup.Run(firstOctet = 10, start = 30, end = 50, missing = null, patterns = range(30, 50)),
                TargetGroup.Run(firstOctet = 10, start = 110, end = 121, missing = null, patterns = range(110, 121)),
                TargetGroup.Run(
                    firstOctet = 10,
                    start = 140,
                    end = 150,
                    missing = 148,
                    patterns = range(140, 150, skip = 148)
                ),
            ),
            groups
        )
        assertEquals(43, groups.sumOf { it.patterns.size })
    }

    @Test
    fun builtInDefaultTargetsFormThreeRuns() {
        val groups = groupTargets(IpPatternMatcher.DEFAULT_TARGETS)

        assertEquals(3, groups.size)
        assertTrue(groups.all { it is TargetGroup.Run })
        assertEquals(43, groups.sumOf { it.patterns.size })
    }

    @Test
    fun otherPatternsKeepInputOrderAfterRuns() {
        val groups = groupTargets(
            listOf("171.", "10.31", "113.22.*", "10.30", "27.72.10.5", "10.32", "10.200")
        )

        assertEquals(
            listOf(
                TargetGroup.Run(10, 30, 32, null, listOf("10.30", "10.31", "10.32")),
                TargetGroup.Other(listOf("171.", "113.22.*", "27.72.10.5", "10.200")),
            ),
            groups
        )
    }

    @Test
    fun emptyListHasNoGroups() {
        assertEquals(emptyList<TargetGroup>(), groupTargets(emptyList()))
    }

    @Test
    fun runsAreSortedByFirstOctetAndNeverCrossIt() {
        val groups = groupTargets(listOf("11.6", "10.8", "11.5", "10.7", "10.255", "11.0"))

        assertEquals(
            listOf(
                TargetGroup.Run(10, 7, 8, null, listOf("10.7", "10.8")),
                TargetGroup.Run(11, 5, 6, null, listOf("11.5", "11.6")),
                TargetGroup.Other(listOf("10.255", "11.0")),
            ),
            groups
        )
    }

    @Test
    fun secondGapEndsTheRun() {
        val groups = groupTargets(listOf("10.1", "10.3", "10.5"))

        assertEquals(
            listOf(
                TargetGroup.Run(10, 1, 3, 2, listOf("10.1", "10.3")),
                TargetGroup.Other(listOf("10.5")),
            ),
            groups
        )
    }

    @Test
    fun duplicatesAreIgnoredAndNonCanonicalOctetsAreNotGrouped() {
        val groups = groupTargets(listOf("10.30", "10.31", "10.30", "10.032", "300.1", "300.2"))

        assertEquals(
            listOf(
                TargetGroup.Run(10, 30, 31, null, listOf("10.30", "10.31")),
                TargetGroup.Other(listOf("10.032", "300.1", "300.2")),
            ),
            groups
        )
    }
}

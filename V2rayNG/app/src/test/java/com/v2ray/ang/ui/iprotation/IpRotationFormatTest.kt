package com.v2ray.ang.ui.iprotation

import com.v2ray.ang.iprotator.IpPatternMatcher
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class IpRotationFormatTest {
    @Test
    fun formatBytesUsesBinaryUnitsAndVietnameseDecimalComma() {
        assertEquals("0 B", formatBytes(0))
        assertEquals("0 B", formatBytes(-5))
        assertEquals("1023 B", formatBytes(1023))
        assertEquals("1,0 KB", formatBytes(1024))
        assertEquals("1,5 KB", formatBytes(1536))
        assertEquals("186,4 MB", formatBytes((186.4 * 1024 * 1024).toLong()))
        assertEquals("1,2 GB", formatBytes((1.2 * 1024 * 1024 * 1024).toLong()))
        assertEquals("320,0 KB/s", formatSpeed(320L * 1024))
    }

    @Test
    fun clockAndElapsedFormats() {
        assertEquals("00:00:00", formatClock(0))
        assertEquals("00:00:00", formatClock(-1_000))
        assertEquals("00:12:45", formatClock((12 * 60 + 45) * 1000L))
        assertEquals("27:00:01", formatClock((27 * 3600 + 1) * 1000L))
        assertEquals("0:00", formatElapsed(999))
        assertEquals("0:48", formatElapsed(48_000))
        assertEquals("12:05", formatElapsed((12 * 60 + 5) * 1000L))
    }

    @Test
    fun summarizeTargetsSortsRunsAndCapsAtThreeParts() {
        // Default list: 10.30–10.50, 10.110–10.121, 10.140–10.147, 10.149–10.150 → 4 runs.
        assertEquals("10.30–10.50 · 10.110–10.121 · 10.140–10.147 …", summarizeTargets(IpPatternMatcher.DEFAULT_TARGETS))
        assertEquals("", summarizeTargets(emptyList()))
        assertEquals("10.5", summarizeTargets(listOf("10.5")))
        assertEquals("10.1–10.3 · 113.22.*", summarizeTargets(listOf("10.3", "113.22.*", "10.1", "10.2", "10.2")))
        assertEquals("10.9 · 11.1 · 171.", summarizeTargets(listOf("171.", "11.1", "10.9")))
    }
}

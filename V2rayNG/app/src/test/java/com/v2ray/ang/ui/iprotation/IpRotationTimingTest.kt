package com.v2ray.ang.ui.iprotation

import com.v2ray.ang.iprotator.IpRotationConfig
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class IpRotationTimingTest {

    private val config = IpRotationConfig(targets = listOf("10.30"))

    @Test
    fun validFieldsUpdateOnlyTimingValues() {
        assertEquals(
            config.copy(offSeconds = 5, waitSeconds = 45, maxAttempts = 0),
            timingConfigOrNull(config, "5", " 45 ", "0")
        )
    }

    @Test
    fun boundariesAreAccepted() {
        assertEquals(TIMING_MIN_SECONDS, parseTimingValue("1", TIMING_MIN_SECONDS))
        assertEquals(TIMING_MAX_VALUE, parseTimingValue("9999", TIMING_MIN_SECONDS))
        assertEquals(TIMING_MIN_ATTEMPTS, parseTimingValue("0", TIMING_MIN_ATTEMPTS))
    }

    @Test
    fun emptyOrOutOfRangeFieldsAreRejected() {
        assertNull(timingConfigOrNull(config, "", "30", "50"))
        assertNull(timingConfigOrNull(config, "0", "30", "50"))
        assertNull(timingConfigOrNull(config, "3", "0", "50"))
        assertNull(timingConfigOrNull(config, "3", "30", "-1"))
        assertNull(timingConfigOrNull(config, "3", "30", "10000"))
        assertNull(timingConfigOrNull(config, "3", "abc", "50"))
    }
}

package com.v2ray.ang.iprotator

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Reads the preference format written by the released IpRotatorActivity (getPreferences). */
class IpRotationSettingsStoreTest {

    private fun legacy(vararg values: Pair<String, Any?>) = IpRotationSettingsStore.configFromLegacy(mapOf(*values))

    @Test
    fun mapsEveryLegacyKey() {
        val config = legacy(
            "t" to "113.22.*, 27.72.10.5;171.\n113.22.*",
            "o" to " 5 ",
            "w" to "45",
            "m" to "0",
            "local" to false,
            "v2" to false,
            "share" to true,
            "mode" to 2,
        )
        assertEquals(listOf("113.22.*", "27.72.10.5", "171."), config.targets)
        assertEquals(IpSource.PUBLIC, config.source)
        assertEquals(IpRotationMode.ROOT_AIRPLANE, config.mode)
        assertEquals(5, config.offSeconds)
        assertEquals(45, config.waitSeconds)
        assertEquals(0, config.maxAttempts)
        assertFalse(config.connectXrayOnMatch)
        assertTrue(config.shareWifiAfterConnect)
        assertTrue(config.exitAppWhenDone)
    }

    @Test
    fun mapsRemainingModesAndLocalSource() {
        assertEquals(IpRotationMode.ASSIST_AIRPLANE, legacy("mode" to 0).mode)
        assertEquals(IpRotationMode.ROOT_DATA, legacy("mode" to 1).mode)
        assertEquals(IpSource.MOBILE_INTERFACE, legacy("local" to true).source)
    }

    @Test
    fun missingKeysGiveDefaults() {
        assertEquals(IpRotationConfig(), legacy())
        val config = legacy("mode" to 1)
        assertEquals(IpPatternMatcher.DEFAULT_TARGETS, config.targets)
        assertEquals(IpSource.MOBILE_INTERFACE, config.source)
        assertEquals(3, config.offSeconds)
        assertEquals(30, config.waitSeconds)
        assertEquals(50, config.maxAttempts)
        assertTrue(config.connectXrayOnMatch)
        assertFalse(config.shareWifiAfterConnect)
    }

    @Test
    fun badNumbersGiveDefaults() {
        val config = legacy("o" to "abc", "w" to "", "m" to "1e3")
        assertEquals(3, config.offSeconds)
        assertEquals(30, config.waitSeconds)
        assertEquals(50, config.maxAttempts)
    }

    @Test
    fun wrongTypesGiveDefaults() {
        val config = legacy("o" to 5, "local" to "no", "v2" to "false", "mode" to "1", "t" to 42)
        assertEquals(IpRotationConfig(), config)
    }

    @Test
    fun unknownModeFallsBackToAssistant() {
        assertEquals(IpRotationMode.ASSIST_AIRPLANE, legacy("mode" to 9).mode)
    }

    @Test
    fun outOfRangeNumbersAreClamped() {
        val low = legacy("o" to "-4", "w" to "1", "m" to "-7")
        assertEquals(1, low.offSeconds)
        assertEquals(5, low.waitSeconds)
        assertEquals(0, low.maxAttempts)
        val high = legacy("o" to "120", "w" to "999", "m" to "99999")
        assertEquals(60, high.offSeconds)
        assertEquals(300, high.waitSeconds)
        assertEquals(1000, high.maxAttempts)
    }

    @Test
    fun emptyTargetsGiveDefaults() {
        assertEquals(IpPatternMatcher.DEFAULT_TARGETS, legacy("t" to "").targets)
        assertEquals(IpPatternMatcher.DEFAULT_TARGETS, legacy("t" to " ;, \n").targets)
    }

    @Test
    fun sanitizeSplitsTrimsAndDeduplicatesTargets() {
        val config = IpRotationSettingsStore.sanitize(
            IpRotationConfig(targets = listOf(" 10.30 ", "10.31;10.30", "", "171."), offSeconds = 0)
        )
        assertEquals(listOf("10.30", "10.31", "171."), config.targets)
        assertEquals(1, config.offSeconds)
        assertEquals(IpPatternMatcher.DEFAULT_TARGETS, IpRotationSettingsStore.sanitize(IpRotationConfig(targets = emptyList())).targets)
    }

    @Test
    fun legacyFileNameFollowsActivityLocalClassName() {
        assertEquals("com.v2ray.ang.iprotator.IpRotatorActivity", IpRotationSettingsStore.legacyPrefsName("com.v2ray.ang.ip"))
        assertEquals(
            "com.v2ray.ang.iprotator.IpRotatorActivity",
            IpRotationSettingsStore.legacyPrefsName("com.v2ray.ang.ip.fdroid"),
        )
        assertEquals("iprotator.IpRotatorActivity", IpRotationSettingsStore.legacyPrefsName("com.v2ray.ang"))
        assertEquals("IpRotatorActivity", IpRotationSettingsStore.legacyPrefsName("com.v2ray.ang.iprotator"))
    }
}

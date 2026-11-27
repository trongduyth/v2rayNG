package com.v2ray.ang.iprotator

import android.content.Context
import com.v2ray.ang.AppConfig
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.util.LogUtil

/**
 * Persists [IpRotationConfig] in the MMKV settings store and imports the preferences of the removed
 * IpRotatorActivity once. Kept apart from [IpRotationManager]: this object owns the storage format,
 * the manager owns the run lifecycle and serializes calls into this store.
 */
internal object IpRotationSettingsStore {
    private const val KEY_TARGETS = "pref_iprotation_targets"
    private const val KEY_SOURCE = "pref_iprotation_source"
    private const val KEY_MODE = "pref_iprotation_mode"
    private const val KEY_OFF_SECONDS = "pref_iprotation_off_seconds"
    private const val KEY_WAIT_SECONDS = "pref_iprotation_wait_seconds"
    private const val KEY_MAX_ATTEMPTS = "pref_iprotation_max_attempts"
    private const val KEY_CONNECT_XRAY = "pref_iprotation_connect_xray"
    private const val KEY_SHARE_WIFI = "pref_iprotation_share_wifi"
    private const val KEY_EXIT_APP = "pref_iprotation_exit_app"
    private const val KEY_MIGRATED = "pref_iprotation_migrated"
    private const val TARGET_SEPARATOR = ";"

    private const val OFF_SECONDS_MIN = 1
    private const val OFF_SECONDS_MAX = 60
    private const val WAIT_SECONDS_MIN = 5
    private const val WAIT_SECONDS_MAX = 300
    private const val MAX_ATTEMPTS_LIMIT = 1000

    /** Class of the removed activity; Activity.getPreferences() named its file after it. */
    private const val LEGACY_ACTIVITY_CLASS = "com.v2ray.ang.iprotator.IpRotatorActivity"
    private const val LEGACY_FALLBACK_NAME = "IpRotatorActivity"
    private const val LEGACY_TARGETS = "t"
    private const val LEGACY_OFF_SECONDS = "o"
    private const val LEGACY_WAIT_SECONDS = "w"
    private const val LEGACY_MAX_ATTEMPTS = "m"
    private const val LEGACY_LOCAL_IP = "local"
    private const val LEGACY_CONNECT_XRAY = "v2"
    private const val LEGACY_SHARE_WIFI = "share"
    private const val LEGACY_MODE = "mode"

    fun load(): IpRotationConfig {
        val defaults = IpRotationConfig()
        val storedSource = MmkvManager.decodeSettingsString(KEY_SOURCE)
        return sanitize(
            IpRotationConfig(
                targets = MmkvManager.decodeSettingsString(KEY_TARGETS)?.let { IpPatternMatcher.parse(it) }
                    ?: defaults.targets,
                source = IpSource.entries.firstOrNull { it.name == storedSource } ?: defaults.source,
                mode = IpRotationMode.fromStorage(MmkvManager.decodeSettingsInt(KEY_MODE, defaults.mode.storageValue)),
                offSeconds = MmkvManager.decodeSettingsInt(KEY_OFF_SECONDS, defaults.offSeconds),
                waitSeconds = MmkvManager.decodeSettingsInt(KEY_WAIT_SECONDS, defaults.waitSeconds),
                maxAttempts = MmkvManager.decodeSettingsInt(KEY_MAX_ATTEMPTS, defaults.maxAttempts),
                connectXrayOnMatch = MmkvManager.decodeSettingsBool(KEY_CONNECT_XRAY, defaults.connectXrayOnMatch),
                shareWifiAfterConnect = MmkvManager.decodeSettingsBool(KEY_SHARE_WIFI, defaults.shareWifiAfterConnect),
                exitAppWhenDone = MmkvManager.decodeSettingsBool(KEY_EXIT_APP, defaults.exitAppWhenDone),
            )
        )
    }

    /**
     * Writes every key of [config]. When any write fails the previous values are written back, so
     * the store never mixes two configurations. Returns false on failure.
     */
    fun save(config: IpRotationConfig): Boolean {
        val previous = load()
        if (write(config)) return true
        if (write(previous)) {
            LogUtil.w(AppConfig.TAG, "IpRotationSettingsStore: failed to persist settings; previous values kept")
        } else {
            LogUtil.e(AppConfig.TAG, "IpRotationSettingsStore: failed to persist or restore settings")
        }
        return false
    }

    fun isMigrated(): Boolean = MmkvManager.decodeSettingsBool(KEY_MIGRATED, false)

    fun markMigrated() {
        if (!MmkvManager.encodeSettings(KEY_MIGRATED, true)) {
            LogUtil.w(AppConfig.TAG, "IpRotationSettingsStore: failed to store the migration flag")
        }
    }

    /**
     * Reads the removed activity's preferences, or null when it never saved any. Read-only: the
     * legacy file is only imported, never written, so MMKV stays the single owner of these settings.
     */
    fun readLegacy(context: Context): IpRotationConfig? {
        val names = listOf(legacyPrefsName(context.packageName), LEGACY_FALLBACK_NAME).distinct()
        for (name in names) {
            val values = context.getSharedPreferences(name, Context.MODE_PRIVATE).all
            if (values.isNotEmpty()) return configFromLegacy(values)
        }
        return null
    }

    /** Mirrors Activity.getLocalClassName(), which Activity.getPreferences() used as the file name. */
    internal fun legacyPrefsName(packageName: String): String {
        val cls = LEGACY_ACTIVITY_CLASS
        val len = packageName.length
        return if (cls.startsWith(packageName) && cls.length > len && cls[len] == '.') cls.substring(len + 1) else cls
    }

    /** Maps the legacy IpRotatorActivity preference values; missing or malformed values use defaults. */
    internal fun configFromLegacy(values: Map<String, Any?>): IpRotationConfig {
        val defaults = IpRotationConfig()
        return sanitize(
            IpRotationConfig(
                targets = (values[LEGACY_TARGETS] as? String)?.let { IpPatternMatcher.parse(it) } ?: defaults.targets,
                source = if (values[LEGACY_LOCAL_IP] as? Boolean == false) IpSource.PUBLIC else IpSource.MOBILE_INTERFACE,
                mode = (values[LEGACY_MODE] as? Int)?.let { IpRotationMode.fromStorage(it) } ?: defaults.mode,
                offSeconds = legacyInt(values[LEGACY_OFF_SECONDS], defaults.offSeconds),
                waitSeconds = legacyInt(values[LEGACY_WAIT_SECONDS], defaults.waitSeconds),
                maxAttempts = legacyInt(values[LEGACY_MAX_ATTEMPTS], defaults.maxAttempts),
                connectXrayOnMatch = values[LEGACY_CONNECT_XRAY] as? Boolean ?: defaults.connectXrayOnMatch,
                shareWifiAfterConnect = values[LEGACY_SHARE_WIFI] as? Boolean ?: defaults.shareWifiAfterConnect,
            )
        )
    }

    /** Trims and de-duplicates targets (empty → defaults) and clamps the numeric fields. */
    internal fun sanitize(config: IpRotationConfig): IpRotationConfig {
        val targets = IpPatternMatcher.parse(config.targets.joinToString(TARGET_SEPARATOR))
        return config.copy(
            targets = targets.ifEmpty { IpPatternMatcher.DEFAULT_TARGETS },
            offSeconds = config.offSeconds.coerceIn(OFF_SECONDS_MIN, OFF_SECONDS_MAX),
            waitSeconds = config.waitSeconds.coerceIn(WAIT_SECONDS_MIN, WAIT_SECONDS_MAX),
            maxAttempts = config.maxAttempts.coerceIn(0, MAX_ATTEMPTS_LIMIT),
        )
    }

    /** Same parsing as the legacy intOf(): trimmed integer, negatives raised to 0, else [default]. */
    private fun legacyInt(value: Any?, default: Int): Int =
        (value as? String)?.trim()?.toIntOrNull()?.coerceAtLeast(0) ?: default

    private fun write(config: IpRotationConfig): Boolean {
        // listOf evaluates every write, so a failed key does not skip the remaining ones.
        val results = listOf(
            MmkvManager.encodeSettings(KEY_TARGETS, config.targets.joinToString(TARGET_SEPARATOR)),
            MmkvManager.encodeSettings(KEY_SOURCE, config.source.name),
            MmkvManager.encodeSettings(KEY_MODE, config.mode.storageValue),
            MmkvManager.encodeSettings(KEY_OFF_SECONDS, config.offSeconds),
            MmkvManager.encodeSettings(KEY_WAIT_SECONDS, config.waitSeconds),
            MmkvManager.encodeSettings(KEY_MAX_ATTEMPTS, config.maxAttempts),
            MmkvManager.encodeSettings(KEY_CONNECT_XRAY, config.connectXrayOnMatch),
            MmkvManager.encodeSettings(KEY_SHARE_WIFI, config.shareWifiAfterConnect),
            MmkvManager.encodeSettings(KEY_EXIT_APP, config.exitAppWhenDone),
        )
        return results.all { it }
    }
}

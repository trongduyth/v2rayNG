package com.v2ray.ang.iprotator

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.annotation.StringRes
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.core.LauncherManager
import com.v2ray.ang.dto.UrlContentRequest
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.root.RootManager
import com.v2ray.ang.root.RootProcessRunner
import com.v2ray.ang.util.HttpUtil
import com.v2ray.ang.util.LogUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.Inet4Address
import java.net.NetworkInterface
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Owns the 4G IP rotation loop (cut network → wait for a new IP → compare with targets) and its
 * settings. Lives in the UI process because [AssistService] (airplane toggle without root) does.
 *
 * CONTRACT – implemented by the engine task; callers rely on exactly these members.
 */
object IpRotationManager {
    const val HISTORY_LIMIT = 50
    const val LOG_LIMIT = 300

    private const val WAKE_LOCK_TAG = "4gvpn:iprotation"
    private const val WAKE_LOCK_TIMEOUT_MS = 6 * 60 * 60 * 1000L
    private const val ROOT_COMMAND_TIMEOUT_MS = 20_000L
    private const val PUBLIC_IP_TIMEOUT_MS = 5000
    private const val XRAY_STOP_SETTLE_MS = 1000L
    private const val ASSISTANT_TOGGLE_SETTLE_MS = 1000L
    private const val FIRST_IP_CHECK_DELAY_MS = 2000L
    private const val IP_POLL_INTERVAL_MS = 1000L
    private const val MATCH_TONE_MS = 600
    private const val MATCH_TONE_RELEASE_MS = 1000L

    private val PUBLIC_IP_URLS = listOf(
        "https://api.ipify.org",
        "https://ipv4.icanhazip.com",
        "https://checkip.amazonaws.com",
    )

    /** Name fragments of mobile data interfaces across Qualcomm, MediaTek, Spreadtrum and modems. */
    private val MOBILE_INTERFACE_MARKERS = listOf("rmnet", "ccmni", "pdp", "seth", "wwan", "qmi")
    private val IPV4_REGEX = Regex("\\d+\\.\\d+\\.\\d+\\.\\d+")

    /**
     * Vendor boundary: AOSP shows the default-assistant picker under VOICE_INPUT_SETTINGS, but some
     * OEM builds do not export that screen, so the default-apps screen and then the settings root
     * are tried (prevents a dead button). Remove the fallbacks when apps can request the assistant
     * role directly (RoleManager.ROLE_ASSISTANT is not requestable as of API 37).
     */
    private val ASSISTANT_SETTINGS_ACTIONS = listOf(
        Settings.ACTION_VOICE_INPUT_SETTINGS,
        Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS,
        Settings.ACTION_SETTINGS,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    private val _state = MutableStateFlow(IpRotationState())
    private val _config = MutableStateFlow(IpRotationConfig())

    @Volatile
    private var appContext: Context? = null

    // Guarded by lock.
    private var runJob: Job? = null
    private var refreshJob: Job? = null

    val state: StateFlow<IpRotationState> = _state.asStateFlow()
    val config: StateFlow<IpRotationConfig> = _config.asStateFlow()

    /** Loads settings (migrating the legacy IpRotatorActivity preferences once). Idempotent. */
    fun init(context: Context) {
        val app = context.applicationContext ?: context
        synchronized(lock) {
            if (appContext != null) return
            val loaded = IpRotationSettingsStore.load()
            _config.value = loaded
            _state.update { it.copy(maxAttempts = loaded.maxAttempts, assistantReady = AssistService.instance != null) }
            appContext = app
        }
        if (!IpRotationSettingsStore.isMigrated()) {
            scope.launch { migrateLegacySettings(app) }
        }
    }

    /** Persists [config] and publishes it on [config]. Values are sanitized (non-negative, trimmed). */
    fun updateConfig(config: IpRotationConfig) {
        val clean = IpRotationSettingsStore.sanitize(config)
        synchronized(lock) {
            IpRotationSettingsStore.save(clean)
            // An explicit save supersedes whatever a still-pending legacy migration would import.
            IpRotationSettingsStore.markMigrated()
            _config.value = clean
        }
        _state.update { if (it.running) it else it.copy(maxAttempts = clean.maxAttempts) }
    }

    /**
     * Starts a run. The caller has already ensured a selected server and VPN permission when
     * [connectXray] is true. Returns false when a run is already active.
     */
    fun start(context: Context, connectXray: Boolean): Boolean {
        init(context)
        val app = appContext ?: return false
        synchronized(lock) {
            // A cancelled run is still restoring the network until its job completes.
            if (runJob?.isCompleted == false) return false
            val cfg = _config.value
            val startedAt = System.currentTimeMillis()
            _state.update {
                it.copy(
                    running = true,
                    phase = IpRotationPhase.CHECKING,
                    attempt = 0,
                    maxAttempts = cfg.maxAttempts,
                    history = emptyList(),
                    distinctIps = 0,
                    startedAtMillis = startedAt,
                    outcome = null,
                    log = emptyList(),
                )
            }
            runJob = scope.launch { runRotation(app, cfg, connectXray, startedAt) }
        }
        return true
    }

    /** Cancels the active run; network is switched back on before the run ends. */
    fun stop() {
        val job = synchronized(lock) { runJob } ?: return
        if (job.isCompleted || job.isCancelled) return
        log(R.string.iprot_log_user_stop)
        job.cancel()
    }

    /** Re-reads current IP (when not running) and assistant readiness, off the main thread. */
    fun refreshStatus(context: Context) {
        init(context)
        synchronized(lock) {
            refreshJob?.cancel()
            refreshJob = scope.launch {
                _state.update { it.copy(assistantReady = AssistService.instance != null) }
                if (_state.value.running) return@launch
                val cfg = _config.value
                val ip = readIp(cfg.source)
                ensureActive()
                val pattern = IpPatternMatcher.firstMatch(ip, cfg.targets)
                _state.update { if (it.running) it else it.copy(currentIp = ip, currentIpPattern = pattern) }
            }
        }
    }

    /** Probes root through [RootManager]; stores the result in [IpRotationState.rootAvailable]. */
    suspend fun checkRoot(): Boolean = withContext(Dispatchers.IO) {
        val root = RootManager.refresh()
        _state.update { it.copy(rootAvailable = root) }
        log(if (root) R.string.iprot_log_root_ok else R.string.iprot_log_root_missing)
        root
    }

    /** Opens system settings where the default digital assistant is chosen. */
    fun openAssistantSettings(context: Context): Boolean {
        init(context)
        for (action in ASSISTANT_SETTINGS_ACTIONS) {
            val intent = Intent(action)
            if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                context.startActivity(intent)
                log(R.string.iprot_log_choose_assistant)
                return true
            } catch (e: Exception) {
                LogUtil.w(AppConfig.TAG, "IpRotationManager: cannot open assistant settings $action", e)
            }
        }
        return false
    }

    /** Clears [IpRotationState.outcome] after the UI handled it. */
    fun consumeOutcome() {
        _state.update { it.copy(outcome = null) }
    }

    // ---------------------------------------------------------------- settings

    private fun migrateLegacySettings(app: Context) {
        val legacy = try {
            IpRotationSettingsStore.readLegacy(app)
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "IpRotationManager: failed to read legacy IpRotatorActivity settings", e)
            return
        }
        synchronized(lock) {
            if (IpRotationSettingsStore.isMigrated()) return
            if (legacy != null) {
                // Not marked as migrated on failure, so the import is retried on the next launch.
                if (!IpRotationSettingsStore.save(legacy)) return
                _config.value = legacy
                _state.update { if (it.running) it else it.copy(maxAttempts = legacy.maxAttempts) }
            }
            IpRotationSettingsStore.markMigrated()
        }
    }

    // ---------------------------------------------------------------- run

    private suspend fun runRotation(ctx: Context, cfg: IpRotationConfig, connectXray: Boolean, startedAt: Long) {
        var outcome: IpRotationOutcome = IpRotationOutcome.Cancelled
        val wakeLock = acquireWakeLock(ctx)
        try {
            outcome = validate(ctx, cfg, connectXray) ?: rotate(ctx, cfg, connectXray, startedAt)
        } catch (e: CancellationException) {
            outcome = IpRotationOutcome.Cancelled
            throw e
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "IpRotationManager: rotation failed, mode=${cfg.mode}, source=${cfg.source}", e)
            log(R.string.iprot_log_error, e.toString())
            outcome = IpRotationOutcome.Failed(IpRotationFailure.ERROR)
        } finally {
            releaseWakeLock(wakeLock)
            val finalOutcome = outcome
            _state.update {
                it.copy(
                    running = false,
                    phase = IpRotationPhase.IDLE,
                    outcome = finalOutcome,
                    lastMatch = finalOutcome as? IpRotationOutcome.Matched ?: it.lastMatch,
                )
            }
        }
    }

    /** Returns the failure that prevents a run, or null when the run may proceed. */
    private fun validate(ctx: Context, cfg: IpRotationConfig, connectXray: Boolean): IpRotationOutcome.Failed? {
        if (cfg.targets.isEmpty()) {
            log(R.string.iprot_log_no_targets)
            return IpRotationOutcome.Failed(IpRotationFailure.NO_TARGETS)
        }
        if (connectXray) {
            DefaultServer.ensure(ctx)
            if (MmkvManager.getSelectServer().isNullOrEmpty()) {
                log(R.string.iprot_log_no_server)
                return IpRotationOutcome.Failed(IpRotationFailure.NO_SERVER)
            }
        }
        if (cfg.mode == IpRotationMode.ASSIST_AIRPLANE) {
            val ready = AssistService.instance != null
            _state.update { it.copy(assistantReady = ready) }
            if (!ready) {
                log(R.string.iprot_log_not_assistant)
                return IpRotationOutcome.Failed(IpRotationFailure.NOT_ASSISTANT)
            }
        } else {
            val root = RootManager.isRootAvailable(forceRefresh = true)
            _state.update { it.copy(rootAvailable = root) }
            if (!root) {
                log(R.string.iprot_log_no_root)
                return IpRotationOutcome.Failed(IpRotationFailure.NO_ROOT)
            }
        }
        return null
    }

    private suspend fun rotate(
        ctx: Context,
        cfg: IpRotationConfig,
        connectXray: Boolean,
        startedAt: Long,
    ): IpRotationOutcome {
        val patterns = cfg.targets
        log(R.string.iprot_log_start, patterns.joinToString(", "), ctx.getString(modeLabel(cfg.mode)))
        val seen = LinkedHashSet<String>()

        // The mobile-interface IP is readable while Xray runs: when it already matches, Xray is kept.
        val interfaceIp = if (cfg.source == IpSource.MOBILE_INTERFACE) readIp(cfg.source) else null
        if (interfaceIp != null) {
            seen.add(interfaceIp)
            val pattern = recordSeen(interfaceIp, patterns, duplicate = false, distinct = seen.size)
            log(R.string.iprot_log_initial_ip, interfaceIp)
            if (pattern != null) return finishMatch(ctx, cfg, connectXray, interfaceIp, pattern, 0, startedAt)
        }
        if (connectXray) {
            LauncherManager.stopService(ctx)
            log(R.string.iprot_log_xray_stopped)
            delay(XRAY_STOP_SETTLE_MS)
        }
        if (interfaceIp == null) {
            val ip = readIp(cfg.source)
            if (ip == null) {
                publishIp(null, patterns)
                log(R.string.iprot_log_initial_ip, ctx.getString(R.string.iprot_ip_unavailable))
            } else {
                seen.add(ip)
                val pattern = recordSeen(ip, patterns, duplicate = false, distinct = seen.size)
                log(R.string.iprot_log_initial_ip, ip)
                if (pattern != null) return finishMatch(ctx, cfg, connectXray, ip, pattern, 0, startedAt)
            }
        }

        var attempt = 0
        var networkCut = false
        try {
            while (cfg.maxAttempts == 0 || attempt < cfg.maxAttempts) {
                currentCoroutineContext().ensureActive()
                attempt++
                val current = attempt
                _state.update { it.copy(attempt = current, phase = IpRotationPhase.NETWORK_OFF) }
                log(R.string.iprot_log_attempt_cut, current)
                networkCut = true
                setNetwork(cfg.mode, on = false)
                delay(cfg.offSeconds * 1000L)
                log(R.string.iprot_log_network_on)
                setNetwork(cfg.mode, on = true)
                networkCut = false

                _state.update { it.copy(phase = IpRotationPhase.WAITING_IP) }
                val ip = waitForIp(ctx, cfg)
                if (ip == null) {
                    publishIp(null, patterns)
                    log(R.string.iprot_log_no_ip, cfg.waitSeconds)
                    continue
                }
                val isNew = seen.add(ip)
                val pattern = recordSeen(ip, patterns, duplicate = !isNew, distinct = seen.size)
                log(if (isNew) R.string.iprot_log_ip else R.string.iprot_log_ip_duplicate, ip)
                if (pattern != null) return finishMatch(ctx, cfg, connectXray, ip, pattern, current, startedAt)
            }
        } finally {
            if (networkCut) {
                withContext(NonCancellable) { restoreNetwork(cfg.mode) }
            }
        }
        log(R.string.iprot_log_exhausted, attempt, seen.size)
        return IpRotationOutcome.Exhausted(attempt, seen.size)
    }

    private suspend fun finishMatch(
        ctx: Context,
        cfg: IpRotationConfig,
        connectXray: Boolean,
        ip: String,
        pattern: String,
        attempts: Int,
        startedAt: Long,
    ): IpRotationOutcome.Matched {
        _state.update { it.copy(phase = IpRotationPhase.CONNECTING_XRAY, currentIp = ip, currentIpPattern = pattern) }
        log(R.string.iprot_log_matched, ip, pattern, attempts)
        if (connectXray) {
            log(R.string.iprot_log_connecting)
            // The run is decided once matched: finish connecting even if stop() arrives meanwhile.
            withContext(NonCancellable + Dispatchers.Main) { startXray(ctx, cfg) }
        }
        playMatchTone()
        return IpRotationOutcome.Matched(ip, pattern, attempts, System.currentTimeMillis() - startedAt, connectXray)
    }

    /** Main thread: LauncherManager shows toasts. */
    private fun startXray(ctx: Context, cfg: IpRotationConfig) {
        try {
            if (cfg.shareWifiAfterConnect) {
                ShareManager.setEnabled(ctx, true)
                log(R.string.iprot_log_share_enabled, ShareManager.PROXY_PORT, PacServer.PAC_PORT)
            }
            if (!LauncherManager.startServiceFromToggle(ctx)) log(R.string.iprot_log_xray_start_failed)
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "IpRotationManager: failed to start Xray after a match", e)
            log(R.string.iprot_log_xray_start_error, e.toString())
        }
    }

    private fun playMatchTone() {
        val tone = try {
            ToneGenerator(AudioManager.STREAM_NOTIFICATION, 100)
        } catch (e: RuntimeException) {
            LogUtil.w(AppConfig.TAG, "IpRotationManager: match tone unavailable", e)
            return
        }
        tone.startTone(ToneGenerator.TONE_PROP_ACK, MATCH_TONE_MS)
        scope.launch {
            delay(MATCH_TONE_RELEASE_MS)
            tone.release()
        }
    }

    /** Waits up to [IpRotationConfig.waitSeconds] for the network to return an IP. */
    private suspend fun waitForIp(ctx: Context, cfg: IpRotationConfig): String? {
        val deadline = System.currentTimeMillis() + cfg.waitSeconds * 1000L
        delay(FIRST_IP_CHECK_DELAY_MS)
        while (System.currentTimeMillis() < deadline) {
            if (cfg.source == IpSource.MOBILE_INTERFACE || hasInternetNetwork(ctx)) {
                readIp(cfg.source)?.let { return it }
            }
            delay(IP_POLL_INTERVAL_MS)
        }
        return null
    }

    // ---------------------------------------------------------------- network

    private suspend fun setNetwork(mode: IpRotationMode, on: Boolean) {
        when (mode) {
            IpRotationMode.ASSIST_AIRPLANE -> {
                // Platform boundary: since Android 4.2 (API 17) only privileged apps may write
                // airplane mode. The default digital assistant may start
                // Settings.ACTION_VOICE_CONTROL_AIRPLANE_MODE (API 23+) from its voice session, which
                // AssistService/AssistSessionService do, so rotation works without root. Remove when
                // a non-privileged airplane-mode API exists (none as of API 37).
                // Airplane mode ON = network OFF.
                if (!AssistService.setAirplane(!on)) log(R.string.iprot_log_assistant_lost)
                delay(ASSISTANT_TOGGLE_SETTLE_MS)
            }
            IpRotationMode.ROOT_DATA -> su("svc data ${if (on) "enable" else "disable"}")
            IpRotationMode.ROOT_AIRPLANE -> setAirplaneModeAsRoot(enabled = !on)
        }
    }

    /**
     * Platform boundary: Android 11 (API 30) added `cmd connectivity airplane-mode`, which also
     * switches the radios. Below API 30 writing the global setting alone leaves the radios on, so
     * the AIRPLANE_MODE broadcast is sent as well (prevents a cut that never happens). Remove the
     * pre-30 branch when minSdk reaches 30.
     */
    private fun setAirplaneModeAsRoot(enabled: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            su("cmd connectivity airplane-mode ${if (enabled) "enable" else "disable"}")
        } else {
            su(
                "settings put global airplane_mode_on ${if (enabled) 1 else 0}" +
                    " && am broadcast -a android.intent.action.AIRPLANE_MODE --ez state $enabled"
            )
        }
    }

    private suspend fun restoreNetwork(mode: IpRotationMode) {
        try {
            setNetwork(mode, on = true)
            log(R.string.iprot_log_network_restored)
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "IpRotationManager: failed to switch the network back on, mode=$mode", e)
        }
    }

    /** Runs [command] as root with a bounded wait; returns false when su is missing, denied or fails. */
    private fun su(command: String): Boolean = try {
        val result = RootProcessRunner.run(listOf("su", "-c", command), ROOT_COMMAND_TIMEOUT_MS, 4096)
        if (result.code != 0) {
            LogUtil.w(AppConfig.TAG, "IpRotationManager: root command exited ${result.code}: ${result.output.trim()}")
        }
        result.code == 0
    } catch (e: Exception) {
        if (e is InterruptedException) Thread.currentThread().interrupt()
        LogUtil.w(AppConfig.TAG, "IpRotationManager: root command failed", e)
        false
    }

    private fun hasInternetNetwork(ctx: Context): Boolean {
        val cm = ctx.getSystemService(ConnectivityManager::class.java) ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun readIp(source: IpSource): String? = when (source) {
        IpSource.MOBILE_INTERFACE -> mobileInterfaceIp()
        IpSource.PUBLIC -> publicIp()
    }

    private fun publicIp(): String? {
        for (url in PUBLIC_IP_URLS) {
            val body = HttpUtil.getUrlContent(UrlContentRequest(url, timeout = PUBLIC_IP_TIMEOUT_MS)) ?: continue
            val ip = body.lineSequence().firstOrNull()?.trim() ?: continue
            if (IPV4_REGEX.matches(ip)) return ip
        }
        return null
    }

    /**
     * IPv4 of the mobile data interface. Phones often have several rmnet interfaces at once
     * (internet + IMS/VoLTE, e.g. rmnet_data1 = 10.39.x.x and rmnet_data3 = 9.160.x.x), so the
     * cellular network that carries INTERNET is asked first; the raw interface scan is a fallback.
     */
    private fun mobileInterfaceIp(): String? = cellularInternetIp() ?: scanMobileInterfaces()

    /** IPv4 of the cellular network with INTERNET capability (validated one first). */
    @Suppress("DEPRECATION")
    private fun cellularInternetIp(): String? {
        try {
            val cm = appContext?.getSystemService(ConnectivityManager::class.java) ?: return null
            val candidates = cm.allNetworks.mapNotNull { network ->
                val caps = cm.getNetworkCapabilities(network) ?: return@mapNotNull null
                if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) return@mapNotNull null
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return@mapNotNull null
                if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return@mapNotNull null
                val ip = cm.getLinkProperties(network)?.linkAddresses
                    ?.map { it.address }
                    ?.firstOrNull { it is Inet4Address && !it.isLoopbackAddress }
                    ?.hostAddress ?: return@mapNotNull null
                ip to caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            }
            return (candidates.firstOrNull { it.second } ?: candidates.firstOrNull())?.first
        } catch (e: Exception) {
            LogUtil.w(AppConfig.TAG, "IpRotationManager: failed to read the cellular network address", e)
        }
        return null
    }

    /** Fallback: first IPv4 on an interface named rmnet / ccmni / pdp ... */
    private fun scanMobileInterfaces(): String? {
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null
            for (ni in interfaces.toList()) {
                if (!ni.isUp || ni.isLoopback) continue
                val name = ni.name.lowercase(Locale.US)
                if (MOBILE_INTERFACE_MARKERS.none { name.contains(it) }) continue
                for (address in ni.inetAddresses.toList()) {
                    if (address is Inet4Address && !address.isLoopbackAddress) return address.hostAddress
                }
            }
        } catch (e: Exception) {
            LogUtil.w(AppConfig.TAG, "IpRotationManager: failed to read the mobile interface address", e)
        }
        return null
    }

    // ---------------------------------------------------------------- state helpers

    private fun publishIp(ip: String?, patterns: List<String>) {
        val pattern = IpPatternMatcher.firstMatch(ip, patterns)
        _state.update { it.copy(currentIp = ip, currentIpPattern = pattern) }
    }

    /** Publishes [ip] as current and prepends it to the history; returns the matched pattern. */
    private fun recordSeen(ip: String, patterns: List<String>, duplicate: Boolean, distinct: Int): String? {
        val pattern = IpPatternMatcher.firstMatch(ip, patterns)
        val entry = SeenIp(ip, System.currentTimeMillis(), matches = pattern != null, duplicate = duplicate)
        _state.update {
            it.copy(
                currentIp = ip,
                currentIpPattern = pattern,
                history = (listOf(entry) + it.history).take(HISTORY_LIMIT),
                distinctIps = distinct,
            )
        }
        return pattern
    }

    @StringRes
    private fun modeLabel(mode: IpRotationMode): Int = when (mode) {
        IpRotationMode.ASSIST_AIRPLANE -> R.string.iprot_mode_assist_airplane
        IpRotationMode.ROOT_DATA -> R.string.iprot_mode_root_data
        IpRotationMode.ROOT_AIRPLANE -> R.string.iprot_mode_root_airplane
    }

    /** Appends "HH:mm:ss  message" to [IpRotationState.log]. No-op before [init]. */
    private fun log(@StringRes resId: Int, vararg args: Any) {
        val ctx = appContext ?: return
        val message = if (args.isEmpty()) ctx.getString(resId) else ctx.getString(resId, *args)
        val line = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date()) + "  " + message
        _state.update { it.copy(log = (it.log + line).takeLast(LOG_LIMIT)) }
    }

    private fun acquireWakeLock(ctx: Context): PowerManager.WakeLock? = try {
        ctx.getSystemService(PowerManager::class.java)
            ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG)
            ?.apply {
                setReferenceCounted(false)
                acquire(WAKE_LOCK_TIMEOUT_MS)
            }
    } catch (e: Exception) {
        LogUtil.w(AppConfig.TAG, "IpRotationManager: wake lock unavailable", e)
        null
    }

    private fun releaseWakeLock(wakeLock: PowerManager.WakeLock?) {
        try {
            if (wakeLock?.isHeld == true) wakeLock.release()
        } catch (e: Exception) {
            LogUtil.w(AppConfig.TAG, "IpRotationManager: failed to release the wake lock", e)
        }
    }
}

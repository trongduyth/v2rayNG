package com.v2ray.ang.iprotator

/** How the network is cut so the carrier hands out a new 4G IP. */
enum class IpRotationMode(val storageValue: Int) {
    /** Digital-assistant session toggles airplane mode (no root). */
    ASSIST_AIRPLANE(0),

    /** `su -c svc data disable/enable`. */
    ROOT_DATA(1),

    /** `su` airplane mode. */
    ROOT_AIRPLANE(2);

    companion object {
        fun fromStorage(value: Int): IpRotationMode =
            entries.firstOrNull { it.storageValue == value } ?: ASSIST_AIRPLANE
    }
}

/** Which IP is compared with the target list. */
enum class IpSource {
    /** IPv4 of the mobile data interface (rmnet/ccmni/...); readable while Xray runs. */
    MOBILE_INTERFACE,

    /** Public IP from an echo service; requires Xray to be stopped. */
    PUBLIC
}

data class IpRotationConfig(
    val targets: List<String> = IpPatternMatcher.DEFAULT_TARGETS,
    val source: IpSource = IpSource.MOBILE_INTERFACE,
    val mode: IpRotationMode = IpRotationMode.ASSIST_AIRPLANE,
    val offSeconds: Int = 3,
    val waitSeconds: Int = 30,
    /** 0 = unlimited. */
    val maxAttempts: Int = 50,
    val connectXrayOnMatch: Boolean = true,
    val shareWifiAfterConnect: Boolean = false,
    val exitAppWhenDone: Boolean = true,
)

data class SeenIp(
    val ip: String,
    val timeMillis: Long,
    val matches: Boolean,
    val duplicate: Boolean,
)

enum class IpRotationPhase { IDLE, CHECKING, NETWORK_OFF, WAITING_IP, CONNECTING_XRAY }

enum class IpRotationFailure { NO_TARGETS, NOT_ASSISTANT, NO_ROOT, NO_SERVER, ERROR }

sealed interface IpRotationOutcome {
    data class Matched(
        val ip: String,
        val pattern: String,
        val attempts: Int,
        val durationMillis: Long,
        val connectXray: Boolean,
    ) : IpRotationOutcome

    data class Exhausted(val attempts: Int, val distinctIps: Int) : IpRotationOutcome
    data object Cancelled : IpRotationOutcome
    data class Failed(val reason: IpRotationFailure) : IpRotationOutcome
}

data class IpRotationState(
    val running: Boolean = false,
    val phase: IpRotationPhase = IpRotationPhase.IDLE,
    /** 1-based attempt of the current run; 0 before the first network cut. */
    val attempt: Int = 0,
    val maxAttempts: Int = 50,
    val currentIp: String? = null,
    /** Target pattern matched by [currentIp], or null when out of range / unknown. */
    val currentIpPattern: String? = null,
    /** Newest first, at most [IpRotationManager.HISTORY_LIMIT] items. */
    val history: List<SeenIp> = emptyList(),
    val distinctIps: Int = 0,
    val startedAtMillis: Long = 0L,
    /** Result of the last finished run until the UI consumes it. */
    val outcome: IpRotationOutcome? = null,
    /** The last successful match, kept for the connected screen. */
    val lastMatch: IpRotationOutcome.Matched? = null,
    /** Newest last, at most [IpRotationManager.LOG_LIMIT] lines formatted "HH:mm:ss  message". */
    val log: List<String> = emptyList(),
    val assistantReady: Boolean = false,
    /** null = not checked yet. */
    val rootAvailable: Boolean? = null,
)

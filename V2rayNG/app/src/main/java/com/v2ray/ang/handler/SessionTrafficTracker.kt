package com.v2ray.ang.handler

import android.net.TrafficStats
import android.os.Process
import android.os.SystemClock
import com.v2ray.ang.AppConfig
import com.v2ray.ang.util.LogUtil

data class SessionTraffic(
    val startedAtMillis: Long,
    val rxBytes: Long,
    val txBytes: Long,
    val rxBytesPerSecond: Long,
    val txBytesPerSecond: Long,
)

/**
 * Data used by this app's UID since Xray started (Xray's outbound sockets belong to this UID, so
 * this covers VPN, proxy-only and shared-LAN traffic). The baseline is persisted so reopening the
 * app keeps the session total.
 *
 * CONTRACT – implemented by the engine task.
 */
object SessionTrafficTracker {
    /** Wall-clock start of the session; 0 = no baseline. Written last, so it marks a complete baseline. */
    private const val KEY_START = "pref_session_traffic_start"
    private const val KEY_RX = "pref_session_traffic_rx"
    private const val KEY_TX = "pref_session_traffic_tx"

    /** SystemClock.elapsedRealtime() at the baseline; a smaller current value means a reboot. */
    private const val KEY_ELAPSED = "pref_session_traffic_elapsed"

    private var lastSampleElapsed = 0L
    private var lastRx = -1L
    private var lastTx = -1L

    /** running=true: store a baseline unless one exists; running=false: clear it. */
    @Synchronized
    fun onServiceRunning(running: Boolean) {
        if (!running) {
            clearBaseline()
            return
        }
        val hasBaseline = MmkvManager.decodeSettingsLong(KEY_START, 0L) > 0L
        val sameBoot = SystemClock.elapsedRealtime() >= MmkvManager.decodeSettingsLong(KEY_ELAPSED, 0L)
        if (hasBaseline && sameBoot) return
        val (rx, tx) = readCounters() ?: return
        storeBaseline(rx, tx)
    }

    /** null when there is no baseline or TrafficStats is unsupported. Call off the main thread. */
    @Synchronized
    fun sample(): SessionTraffic? {
        var startedAt = MmkvManager.decodeSettingsLong(KEY_START, 0L)
        if (startedAt <= 0L) return null
        val (rx, tx) = readCounters() ?: return null
        val now = SystemClock.elapsedRealtime()
        var baseRx = MmkvManager.decodeSettingsLong(KEY_RX, 0L)
        var baseTx = MmkvManager.decodeSettingsLong(KEY_TX, 0L)
        val rebooted = now < MmkvManager.decodeSettingsLong(KEY_ELAPSED, 0L)
        if (rebooted || rx < baseRx || tx < baseTx) {
            // UID counters restart at 0 after a reboot: start a new baseline at the current values.
            startedAt = storeBaseline(rx, tx) ?: return null
            baseRx = rx
            baseTx = tx
            resetSpeed()
        }

        val elapsed = now - lastSampleElapsed
        val hasPrevious = lastRx >= 0L && lastTx >= 0L && elapsed > 0L
        val rxSpeed = if (hasPrevious && rx >= lastRx) (rx - lastRx) * 1000L / elapsed else 0L
        val txSpeed = if (hasPrevious && tx >= lastTx) (tx - lastTx) * 1000L / elapsed else 0L
        lastSampleElapsed = now
        lastRx = rx
        lastTx = tx
        return SessionTraffic(startedAt, rx - baseRx, tx - baseTx, rxSpeed, txSpeed)
    }

    private fun readCounters(): Pair<Long, Long>? {
        val uid = Process.myUid()
        val rx = TrafficStats.getUidRxBytes(uid)
        val tx = TrafficStats.getUidTxBytes(uid)
        if (rx == TrafficStats.UNSUPPORTED.toLong() || tx == TrafficStats.UNSUPPORTED.toLong()) return null
        return rx to tx
    }

    /**
     * Writes a baseline at the current time. The start key is cleared first and written last, so a
     * failed write leaves no baseline instead of a mixed one. Returns the start time, or null.
     */
    private fun storeBaseline(rx: Long, tx: Long): Long? {
        val startedAt = System.currentTimeMillis()
        val ok = MmkvManager.encodeSettings(KEY_START, 0L) &&
            MmkvManager.encodeSettings(KEY_RX, rx) &&
            MmkvManager.encodeSettings(KEY_TX, tx) &&
            MmkvManager.encodeSettings(KEY_ELAPSED, SystemClock.elapsedRealtime()) &&
            MmkvManager.encodeSettings(KEY_START, startedAt)
        if (!ok) {
            MmkvManager.encodeSettings(KEY_START, 0L)
            LogUtil.w(AppConfig.TAG, "SessionTrafficTracker: failed to store the traffic baseline")
            return null
        }
        return startedAt
    }

    private fun clearBaseline() {
        if (!MmkvManager.encodeSettings(KEY_START, 0L)) {
            LogUtil.w(AppConfig.TAG, "SessionTrafficTracker: failed to clear the traffic baseline")
        }
        resetSpeed()
    }

    private fun resetSpeed() {
        lastSampleElapsed = 0L
        lastRx = -1L
        lastTx = -1L
    }
}

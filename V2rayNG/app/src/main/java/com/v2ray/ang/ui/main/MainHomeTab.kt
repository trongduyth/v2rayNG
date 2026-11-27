package com.v2ray.ang.ui.main

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.v2ray.ang.R
import com.v2ray.ang.extension.delay
import com.v2ray.ang.handler.SessionTraffic
import com.v2ray.ang.iprotator.IpRotationConfig
import com.v2ray.ang.iprotator.IpRotationFailure
import com.v2ray.ang.iprotator.IpRotationOutcome
import com.v2ray.ang.iprotator.IpRotationPhase
import com.v2ray.ang.iprotator.IpRotationState
import com.v2ray.ang.iprotator.IpSource
import com.v2ray.ang.iprotator.SeenIp
import com.v2ray.ang.ui.compose.statusErrorColor
import com.v2ray.ang.ui.compose.statusOkColor
import com.v2ray.ang.ui.compose.statusWarnColor
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Selected Xray server as shown on the home tab. */
data class SelectedServerInfo(val name: String, val typeLabel: String)

private enum class HomeMode { Idle, Scanning, Connected }

private val MonoFamily = FontFamily.Monospace
private const val HOME_IP_REFRESH_MS = 5_000L

@Composable
fun MainHomeTab(
    rotation: IpRotationState,
    config: IpRotationConfig,
    isRunning: Boolean,
    server: SelectedServerInfo?,
    delayMillis: Long?,
    traffic: SessionTraffic?,
    shareEnabled: Boolean,
    onAction: (MainAction) -> Unit,
    onNavigate: (MainDestination) -> Unit,
    onOpenServers: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val mode = when {
        rotation.running -> HomeMode.Scanning
        isRunning -> HomeMode.Connected
        else -> HomeMode.Idle
    }
    var showLog by rememberSaveable { mutableStateOf(false) }
    val latestOnAction by rememberUpdatedState(onAction)

    // Keep the IP card and assistant status fresh while no run owns the network.
    LaunchedEffect(rotation.running) {
        if (rotation.running) return@LaunchedEffect
        while (true) {
            latestOnAction(MainAction.RefreshIpStatus)
            delay(HOME_IP_REFRESH_MS)
        }
    }
    // Measure the delay once Xray is up.
    LaunchedEffect(isRunning) {
        if (isRunning) {
            delay(1_500)
            latestOnAction(MainAction.TestCurrentServer)
        }
    }
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            value = System.currentTimeMillis()
            delay(1_000)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        HomeHeader(mode = mode, onShowLog = { showLog = true })
        when (mode) {
            HomeMode.Idle -> IdleContent(rotation, config, server, onAction, onOpenServers)
            HomeMode.Scanning -> ScanningContent(rotation, config, now, onAction, onShowLog = { showLog = true })
            HomeMode.Connected -> ConnectedContent(
                rotation, server, delayMillis, traffic, shareEnabled, now, onAction, onNavigate, onOpenServers
            )
        }
        Spacer(Modifier.height(4.dp))
    }

    if (showLog) {
        LogDialog(lines = rotation.log, onDismiss = { showLog = false })
    }
}

// ---------------------------------------------------------------- header

@Composable
private fun HomeHeader(mode: HomeMode, onShowLog: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.primary),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painterResource(R.drawable.ic_shield_24dp),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(18.dp)
            )
        }
        Text(
            text = stringResource(R.string.app_name),
            style = MaterialTheme.typography.titleMedium,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f)
        )
        when (mode) {
            HomeMode.Scanning -> StatusPill(stringResource(R.string.home_status_scanning), statusWarnColor(), dot = true)
            HomeMode.Connected -> StatusPill(stringResource(R.string.home_status_connected), statusOkColor(), dot = true)
            HomeMode.Idle -> Unit
        }
        IconButton(onClick = onShowLog) {
            Icon(
                painterResource(R.drawable.ic_description_24dp),
                contentDescription = stringResource(R.string.home_log),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

// ---------------------------------------------------------------- idle

@Composable
private fun IdleContent(
    rotation: IpRotationState,
    config: IpRotationConfig,
    server: SelectedServerInfo?,
    onAction: (MainAction) -> Unit,
    onOpenServers: () -> Unit,
) {
    IpCard(
        label = stringResource(
            if (config.source == IpSource.PUBLIC) R.string.home_ip_label_public else R.string.home_ip_label_mobile
        ),
        ip = rotation.currentIp,
        pattern = rotation.currentIpPattern,
        footer = stringResource(R.string.home_targets_hint, config.targets.size, summarizeTargets(config.targets))
    )

    rotation.outcome?.let { outcome ->
        OutcomeBanner(outcome = outcome, onAction = onAction)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        val accent = MaterialTheme.colorScheme.primary
        val startLabel = stringResource(R.string.home_start_cd)
        HaloCircle(color = accent, diameter = 128) {
            Surface(
                onClick = { onAction(MainAction.StartIpRotation(connectXray = config.connectXrayOnMatch)) },
                shape = CircleShape,
                color = accent.copy(alpha = 0.12f),
                border = BorderStroke(2.dp, accent),
                modifier = Modifier
                    .fillMaxSize()
                    .semantics { contentDescription = startLabel }
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier.fillMaxSize()
                ) {
                    Icon(
                        painterResource(R.drawable.ic_power_24dp),
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(34.dp)
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.home_start),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp
                    )
                }
            }
        }
        Text(
            text = stringResource(
                if (config.connectXrayOnMatch) R.string.home_start_desc_connect else R.string.home_start_desc_scan_only
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }

    StepRow(
        scan = StepTileModel(
            title = stringResource(R.string.home_step_scan),
            status = if (config.maxAttempts > 0) {
                stringResource(R.string.home_scan_ready, config.maxAttempts)
            } else {
                stringResource(R.string.home_scan_ready_unlimited)
            },
            clickLabel = stringResource(R.string.home_step_scan_cd),
            onClick = { onAction(MainAction.StartIpRotation(connectXray = false)) }
        ),
        xray = StepTileModel(
            title = stringResource(R.string.home_step_xray),
            status = stringResource(R.string.home_xray_off),
            clickLabel = stringResource(R.string.home_step_xray_connect_cd),
            onClick = { onAction(MainAction.ToggleService) }
        ),
        scanActive = false,
        xrayDimmed = false
    )

    ServerRow(server = server, delayMillis = null, onClick = onOpenServers)
}

@Composable
private fun OutcomeBanner(outcome: IpRotationOutcome, onAction: (MainAction) -> Unit) {
    val message = when (outcome) {
        is IpRotationOutcome.Exhausted -> stringResource(R.string.home_outcome_exhausted, outcome.attempts, outcome.distinctIps)
        is IpRotationOutcome.Failed -> stringResource(
            when (outcome.reason) {
                IpRotationFailure.NO_TARGETS -> R.string.home_outcome_no_targets
                IpRotationFailure.NOT_ASSISTANT -> R.string.home_outcome_not_assistant
                IpRotationFailure.NO_ROOT -> R.string.home_outcome_no_root
                IpRotationFailure.NO_SERVER -> R.string.home_outcome_no_server
                IpRotationFailure.ERROR -> R.string.home_outcome_error
            }
        )
        // A successful match shows on the connected screen; a user stop needs no banner.
        is IpRotationOutcome.Matched, IpRotationOutcome.Cancelled -> return
    }
    val warn = statusWarnColor()
    HomeCard(borderColor = warn) {
        Column(Modifier.padding(start = 14.dp, end = 6.dp, top = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val notAssistant = outcome is IpRotationOutcome.Failed &&
                        outcome.reason == IpRotationFailure.NOT_ASSISTANT
                if (notAssistant) {
                    TextButton(onClick = { onAction(MainAction.OpenAssistantSettings) }) {
                        Text(stringResource(R.string.home_outcome_set_assistant))
                    }
                }
                TextButton(onClick = { onAction(MainAction.DismissIpRotationOutcome) }) {
                    Text(stringResource(R.string.home_close))
                }
            }
        }
    }
}

// ---------------------------------------------------------------- scanning

@Composable
private fun ScanningContent(
    rotation: IpRotationState,
    config: IpRotationConfig,
    now: Long,
    onAction: (MainAction) -> Unit,
    onShowLog: () -> Unit,
) {
    val warn = statusWarnColor()
    val elapsed = formatElapsed((now - rotation.startedAtMillis).coerceAtLeast(0L))

    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center
    ) {
        ScanRing(rotation = rotation, color = warn)
    }

    StepRow(
        scan = StepTileModel(
            title = stringResource(R.string.home_step_scan),
            status = stringResource(R.string.home_scan_summary, rotation.distinctIps, elapsed),
            badge = stringResource(R.string.home_scan_running),
            clickLabel = null,
            onClick = null
        ),
        xray = StepTileModel(
            title = stringResource(R.string.home_step_xray),
            status = stringResource(
                if (rotation.phase == IpRotationPhase.CONNECTING_XRAY) R.string.home_phase_connect
                else if (config.connectXrayOnMatch) R.string.home_xray_waiting
                else R.string.home_xray_skip
            ),
            clickLabel = null,
            onClick = null
        ),
        scanActive = true,
        xrayDimmed = true
    )

    HomeCard {
        Column(Modifier.padding(start = 14.dp, end = 6.dp, top = 2.dp, bottom = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.home_seen_title),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onShowLog) { Text(stringResource(R.string.home_view_log)) }
            }
            rotation.history.take(4).forEach { seen -> SeenIpRow(seen) }
        }
    }

    Button(
        onClick = { onAction(MainAction.StopIpRotation) },
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = statusErrorColor()
        ),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
    ) {
        Icon(painterResource(R.drawable.ic_stop_24dp), contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.size(8.dp))
        Text(stringResource(R.string.home_stop), fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
    }
}

@Composable
private fun ScanRing(rotation: IpRotationState, color: Color) {
    val track = MaterialTheme.colorScheme.surfaceContainerHigh
    val progress = if (rotation.maxAttempts > 0) {
        (rotation.attempt.toFloat() / rotation.maxAttempts).coerceIn(0.02f, 1f)
    } else null
    Box(modifier = Modifier.size(164.dp), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val stroke = 8.dp.toPx()
            drawCircle(color = track, radius = size.minDimension / 2 - stroke / 2, style = Stroke(stroke))
            if (progress != null) {
                drawArc(
                    color = color,
                    startAngle = -90f,
                    sweepAngle = 360f * progress,
                    useCenter = false,
                    topLeft = Offset(stroke / 2, stroke / 2),
                    size = Size(size.width - stroke, size.height - stroke),
                    style = Stroke(stroke, cap = StrokeCap.Round)
                )
            }
        }
        if (progress == null) {
            CircularProgressIndicator(
                modifier = Modifier.fillMaxSize(),
                color = color,
                strokeWidth = 8.dp,
                trackColor = Color.Transparent
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                text = if (rotation.maxAttempts > 0) {
                    stringResource(R.string.home_attempt, rotation.attempt, rotation.maxAttempts)
                } else {
                    stringResource(R.string.home_attempt_unlimited, rotation.attempt)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = rotation.currentIp ?: "—",
                fontFamily = MonoFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp,
                maxLines = 1
            )
            IpChip(ip = rotation.currentIp, pattern = rotation.currentIpPattern)
            Text(
                text = stringResource(
                    when (rotation.phase) {
                        IpRotationPhase.NETWORK_OFF -> R.string.home_phase_off
                        IpRotationPhase.WAITING_IP -> R.string.home_phase_wait
                        IpRotationPhase.CONNECTING_XRAY -> R.string.home_phase_connect
                        IpRotationPhase.CHECKING, IpRotationPhase.IDLE -> R.string.home_phase_checking
                    }
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SeenIpRow(seen: SeenIp) {
    val timeFormat = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(26.dp)
            .padding(end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = timeFormat.format(Date(seen.timeMillis)),
            fontFamily = MonoFamily,
            fontSize = 13.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = seen.ip,
            fontFamily = MonoFamily,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = stringResource(
                when {
                    seen.matches -> R.string.home_seen_match
                    seen.duplicate -> R.string.home_seen_dup
                    else -> R.string.home_seen_out
                }
            ),
            style = MaterialTheme.typography.bodySmall,
            color = if (seen.matches) statusOkColor() else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

// ---------------------------------------------------------------- connected

@Composable
private fun ConnectedContent(
    rotation: IpRotationState,
    server: SelectedServerInfo?,
    delayMillis: Long?,
    traffic: SessionTraffic?,
    shareEnabled: Boolean,
    now: Long,
    onAction: (MainAction) -> Unit,
    onNavigate: (MainDestination) -> Unit,
    onOpenServers: () -> Unit,
) {
    val ok = statusOkColor()
    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center
    ) {
        HaloCircle(color = ok, diameter = 104) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(CircleShape)
                    .background(ok.copy(alpha = 0.12f))
                    .border(2.dp, ok, CircleShape),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(
                    painterResource(R.drawable.ic_shield_check_24dp),
                    contentDescription = null,
                    tint = ok,
                    modifier = Modifier.size(26.dp)
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = stringResource(R.string.home_connected),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp
                )
                if (traffic != null) {
                    Text(
                        text = formatClock((now - traffic.startedAtMillis).coerceAtLeast(0L)),
                        fontFamily = MonoFamily,
                        fontSize = 12.sp,
                        color = ok
                    )
                }
            }
        }
    }

    val lastMatch = rotation.lastMatch
    IpCard(
        label = stringResource(R.string.home_ip_label_connected),
        ip = rotation.currentIp,
        pattern = rotation.currentIpPattern,
        footer = lastMatch?.let {
            if (it.attempts == 0) stringResource(R.string.home_matched_already)
            else stringResource(R.string.home_found_after, it.attempts, durationText(it.durationMillis))
        }
    )

    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        StatTile(
            iconRes = R.drawable.ic_arrow_down_24dp,
            label = stringResource(R.string.home_download),
            value = traffic?.let { formatSpeed(it.rxBytesPerSecond) } ?: "—",
            modifier = Modifier.weight(1f)
        )
        StatTile(
            iconRes = R.drawable.ic_arrow_up_24dp,
            label = stringResource(R.string.home_upload),
            value = traffic?.let { formatSpeed(it.txBytesPerSecond) } ?: "—",
            modifier = Modifier.weight(1f)
        )
        StatTile(
            iconRes = R.drawable.ic_flash_on_24dp,
            label = stringResource(R.string.home_delay),
            value = delayMillis?.let { stringResource(R.string.home_delay_value, it) } ?: "—",
            valueColor = if (delayMillis != null) ok else MaterialTheme.colorScheme.onSurface,
            clickLabel = stringResource(R.string.home_delay_cd),
            onClick = { onAction(MainAction.TestCurrentServer) },
            modifier = Modifier.weight(1f)
        )
    }

    HomeCard {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            IconBox(R.drawable.ic_data_usage_24dp, MaterialTheme.colorScheme.onSurfaceVariant)
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.home_data_used),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = traffic?.let { formatBytes(it.rxBytes + it.txBytes) } ?: "—",
                    fontFamily = MonoFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp
                )
            }
            if (traffic != null) {
                Column(horizontalAlignment = Alignment.End) {
                    Text("↓ " + formatBytes(traffic.rxBytes), fontFamily = MonoFamily, fontSize = 12.sp)
                    Text("↑ " + formatBytes(traffic.txBytes), fontFamily = MonoFamily, fontSize = 12.sp)
                }
            }
        }
    }

    ServerRow(server = server, delayMillis = null, onClick = onOpenServers)

    HomeCard {
        Row(
            modifier = Modifier.padding(start = 14.dp, end = 10.dp, top = 2.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            IconBox(R.drawable.ic_wifi_24dp, MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.home_share_title),
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = stringResource(if (shareEnabled) R.string.home_share_on else R.string.home_share_off),
                    fontFamily = if (shareEnabled) MonoFamily else null,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = { onNavigate(MainDestination.ShareWifi) }) {
                Icon(
                    painterResource(R.drawable.ic_qr_code_24dp),
                    contentDescription = stringResource(R.string.home_share_qr_cd)
                )
            }
            val switchLabel = stringResource(R.string.home_share_switch_cd)
            Switch(
                checked = shareEnabled,
                onCheckedChange = { onAction(MainAction.SetShareWifi(it)) },
                modifier = Modifier.semantics { contentDescription = switchLabel }
            )
        }
    }

    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedButton(
            onClick = { onAction(MainAction.StartIpRotation(connectXray = true)) },
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .weight(1f)
                .height(48.dp)
        ) {
            Icon(painterResource(R.drawable.ic_refresh_24dp), contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.size(8.dp))
            Text(stringResource(R.string.home_change_ip))
        }
        Button(
            onClick = { onAction(MainAction.ToggleService) },
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.errorContainer,
                contentColor = statusErrorColor()
            ),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .weight(1f)
                .height(48.dp)
        ) {
            Icon(painterResource(R.drawable.ic_power_24dp), contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.size(8.dp))
            Text(stringResource(R.string.home_disconnect))
        }
    }
}

// ---------------------------------------------------------------- shared pieces

@Composable
private fun HomeCard(
    modifier: Modifier = Modifier,
    borderColor: Color = MaterialTheme.colorScheme.outlineVariant,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, borderColor),
        content = content
    )
}

@Composable
private fun IpCard(label: String, ip: String?, pattern: String?, footer: String?) {
    HomeCard {
        Column(
            Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                IpChip(ip = ip, pattern = pattern)
            }
            Text(
                text = ip ?: "—",
                fontFamily = MonoFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 24.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!footer.isNullOrEmpty()) {
                Text(
                    text = footer,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun IpChip(ip: String?, pattern: String?) {
    when {
        ip == null -> StatusPill(stringResource(R.string.home_chip_no_network), MaterialTheme.colorScheme.onSurfaceVariant)
        pattern != null -> StatusPill(stringResource(R.string.home_chip_match, pattern), statusOkColor())
        else -> StatusPill(stringResource(R.string.home_chip_out_of_range), statusWarnColor())
    }
}

@Composable
private fun StatusPill(text: String, color: Color, dot: Boolean = false) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.16f))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (dot) {
            Box(
                Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(color)
            )
        }
        Text(text = text, color = color, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
    }
}

/** A circle of [diameter] dp with two soft halo rings behind it. */
@Composable
private fun HaloCircle(color: Color, diameter: Int, content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .size((diameter + 32).dp)
            .drawBehind {
                val r = diameter.dp.toPx() / 2
                drawCircle(color.copy(alpha = 0.05f), radius = r + 16.dp.toPx())
                drawCircle(color.copy(alpha = 0.10f), radius = r + 8.dp.toPx())
            },
        contentAlignment = Alignment.Center
    ) {
        Box(Modifier.size(diameter.dp), contentAlignment = Alignment.Center) { content() }
    }
}

private data class StepTileModel(
    val title: String,
    val status: String,
    val clickLabel: String?,
    val onClick: (() -> Unit)?,
    val badge: String? = null,
)

@Composable
private fun StepRow(scan: StepTileModel, xray: StepTileModel, scanActive: Boolean, xrayDimmed: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        StepTile(
            step = 1,
            model = scan,
            iconRes = R.drawable.ic_radar_24dp,
            accent = statusWarnColor(),
            active = scanActive,
            dimmed = false,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
        )
        Icon(
            painterResource(R.drawable.ic_chevron_right_24dp),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.outline,
            modifier = Modifier.size(18.dp)
        )
        StepTile(
            step = 2,
            model = xray,
            iconRes = R.drawable.ic_shield_24dp,
            accent = statusOkColor(),
            active = false,
            dimmed = xrayDimmed,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
        )
    }
}

@Composable
private fun StepTile(
    step: Int,
    model: StepTileModel,
    @DrawableRes iconRes: Int,
    accent: Color,
    active: Boolean,
    dimmed: Boolean,
    modifier: Modifier = Modifier,
) {
    val border = if (active) BorderStroke(1.5.dp, accent) else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    val container = if (active) accent.copy(alpha = 0.08f) else MaterialTheme.colorScheme.surfaceContainer
    val body: @Composable () -> Unit = {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconBox(iconRes, if (dimmed) MaterialTheme.colorScheme.outline else accent)
                Spacer(Modifier.weight(1f))
                Text(
                    text = model.badge ?: stringResource(R.string.home_step, step),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (model.badge != null) accent else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Column {
                Text(
                    model.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (dimmed) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
                )
                Text(model.status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    val onClick = model.onClick
    if (onClick != null) {
        val label = model.clickLabel.orEmpty()
        Surface(
            onClick = onClick,
            shape = RoundedCornerShape(16.dp),
            color = container,
            border = border,
            modifier = modifier.semantics { contentDescription = label },
            content = body
        )
    } else {
        Surface(shape = RoundedCornerShape(16.dp), color = container, border = border, modifier = modifier, content = body)
    }
}

@Composable
private fun IconBox(@DrawableRes iconRes: Int, tint: Color) {
    Box(
        modifier = Modifier
            .size(32.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(tint.copy(alpha = 0.14f)),
        contentAlignment = Alignment.Center
    ) {
        Icon(painterResource(iconRes), contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun ServerRow(server: SelectedServerInfo?, delayMillis: Long?, onClick: () -> Unit) {
    val label = stringResource(R.string.home_server_cd)
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .semantics { contentDescription = label }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            IconBox(R.drawable.ic_globe_24dp, MaterialTheme.colorScheme.onSurfaceVariant)
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.home_server_label),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = server?.let { stringResource(R.string.home_server_value, it.name, it.typeLabel) }
                        ?: stringResource(R.string.home_server_none),
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (delayMillis != null) {
                Text(
                    stringResource(R.string.home_delay_value, delayMillis),
                    fontFamily = MonoFamily,
                    fontSize = 13.sp,
                    color = statusOkColor()
                )
            }
            Icon(
                painterResource(R.drawable.ic_chevron_right_24dp),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.outline
            )
        }
    }
}

@Composable
private fun StatTile(
    @DrawableRes iconRes: Int,
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueColor: Color = MaterialTheme.colorScheme.onSurface,
    clickLabel: String? = null,
    onClick: (() -> Unit)? = null,
) {
    val body: @Composable () -> Unit = {
        Column(
            Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(
                    painterResource(iconRes),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(14.dp)
                )
                Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(
                value,
                fontFamily = MonoFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                color = valueColor,
                maxLines = 1
            )
        }
    }
    val shape = RoundedCornerShape(14.dp)
    val border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    if (onClick != null) {
        val cd = clickLabel.orEmpty()
        Surface(
            onClick = onClick,
            shape = shape,
            color = MaterialTheme.colorScheme.surfaceContainer,
            border = border,
            modifier = modifier.semantics { contentDescription = cd },
            content = body
        )
    } else {
        Surface(shape = shape, color = MaterialTheme.colorScheme.surfaceContainer, border = border, modifier = modifier, content = body)
    }
}

@Composable
private fun LogDialog(lines: List<String>, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.home_log)) },
        text = {
            if (lines.isEmpty()) {
                Text(stringResource(R.string.home_log_empty))
            } else {
                val listState = rememberLazyListState(initialFirstVisibleItemIndex = lines.lastIndex)
                LazyColumn(state = listState, modifier = Modifier.heightIn(max = 420.dp)) {
                    itemsIndexed(lines) { _, line ->
                        Text(line, fontFamily = MonoFamily, fontSize = 12.sp, lineHeight = 16.sp)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.home_close)) }
        }
    )
}

@Composable
private fun durationText(millis: Long): String {
    val totalSeconds = (millis / 1000).coerceAtLeast(0L).toInt()
    return if (totalSeconds >= 60) {
        stringResource(R.string.home_duration_min_sec, totalSeconds / 60, totalSeconds % 60)
    } else {
        stringResource(R.string.home_duration_sec, totalSeconds)
    }
}

// ---------------------------------------------------------------- formatting (JVM-tested)

private val viLocale: Locale = Locale.forLanguageTag("vi")

/** "0 B", "512 B", "1,5 KB", "186,4 MB", "1,2 GB" (binary units, Vietnamese decimal comma). */
internal fun formatBytes(bytes: Long): String {
    val b = bytes.coerceAtLeast(0L)
    if (b < 1024) return "$b B"
    val units = arrayOf("KB", "MB", "GB", "TB")
    var value = b / 1024.0
    var unit = 0
    while (value >= 1024 && unit < units.lastIndex) {
        value /= 1024
        unit++
    }
    return String.format(viLocale, "%.1f %s", value, units[unit])
}

internal fun formatSpeed(bytesPerSecond: Long): String = formatBytes(bytesPerSecond) + "/s"

/** "HH:MM:SS" for an uptime. */
internal fun formatClock(millis: Long): String {
    val s = (millis / 1000).coerceAtLeast(0L)
    return String.format(Locale.US, "%02d:%02d:%02d", s / 3600, (s % 3600) / 60, s % 60)
}

/** "M:SS" for a short run. */
internal fun formatElapsed(millis: Long): String {
    val s = (millis / 1000).coerceAtLeast(0L)
    return String.format(Locale.US, "%d:%02d", s / 60, s % 60)
}

private val twoOctetPattern = Regex("""^(\d{1,3})\.(\d{1,3})$""")

/**
 * Collapses two-octet targets into sorted runs ("10.30–10.50 · 10.110–10.121 · …", max 3 parts);
 * other patterns follow in their original order.
 */
internal fun summarizeTargets(targets: List<String>): String {
    val pairs = targets.mapNotNull { t ->
        twoOctetPattern.matchEntire(t)?.let { it.groupValues[1].toInt() to it.groupValues[2].toInt() }
    }.distinct().sortedWith(compareBy({ it.first }, { it.second }))
    val others = targets.filter { twoOctetPattern.matchEntire(it) == null }
    val parts = mutableListOf<String>()
    var i = 0
    while (i < pairs.size) {
        var j = i
        while (j + 1 < pairs.size && pairs[j + 1].first == pairs[i].first && pairs[j + 1].second == pairs[j].second + 1) j++
        val (head, from) = pairs[i]
        val to = pairs[j].second
        parts += if (from == to) "$head.$from" else "$head.$from–$head.$to"
        i = j + 1
    }
    parts += others
    return if (parts.size <= 3) parts.joinToString(" · ") else parts.take(3).joinToString(" · ") + " …"
}

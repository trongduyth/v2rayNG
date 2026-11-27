package com.v2ray.ang.ui.main

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.v2ray.ang.R
import com.v2ray.ang.iprotator.IpRotationConfig
import com.v2ray.ang.iprotator.IpRotationMode
import com.v2ray.ang.iprotator.IpRotationState
import com.v2ray.ang.iprotator.IpSource
import com.v2ray.ang.ui.compose.SelectListDialog
import com.v2ray.ang.ui.compose.statusOkColor
import com.v2ray.ang.ui.compose.statusWarnColor
import com.v2ray.ang.ui.compose.verticalScrollbar
import com.v2ray.ang.ui.iprotation.TargetGroup
import com.v2ray.ang.ui.iprotation.groupTargets

internal const val TIMING_MIN_SECONDS = 1
internal const val TIMING_MIN_ATTEMPTS = 0
internal const val TIMING_MAX_VALUE = 9999

/** Parses one timing field; null when it is not a whole number in [min]..[TIMING_MAX_VALUE]. */
internal fun parseTimingValue(text: String, min: Int): Int? =
    text.trim().toIntOrNull()?.takeIf { it in min..TIMING_MAX_VALUE }

/** Applies the timing dialog fields to [config]; null when any field is invalid. */
internal fun timingConfigOrNull(
    config: IpRotationConfig,
    offSeconds: String,
    waitSeconds: String,
    maxAttempts: String,
): IpRotationConfig? {
    val off = parseTimingValue(offSeconds, TIMING_MIN_SECONDS) ?: return null
    val wait = parseTimingValue(waitSeconds, TIMING_MIN_SECONDS) ?: return null
    val attempts = parseTimingValue(maxAttempts, TIMING_MIN_ATTEMPTS) ?: return null
    return config.copy(offSeconds = off, waitSeconds = wait, maxAttempts = attempts)
}

/** Dialog opened from the tab; transient presentation state only. */
private enum class SettingsTabDialog { None, Source, Mode, Timing }

private val RowMinHeight = 58.dp
private const val SUMMARY_MAX_PARTS = 4

@Composable
fun MainSettingsTab(
    rotationState: IpRotationState,
    config: IpRotationConfig,
    onAction: (MainAction) -> Unit,
    onNavigate: (MainDestination) -> Unit,
    modifier: Modifier = Modifier,
) {
    // ON_RESUME is also delivered when the tab enters composition, so this covers the first
    // display and the return from the system assistant settings.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { onAction(MainAction.RefreshIpStatus) }

    var dialog by rememberSaveable { mutableStateOf(SettingsTabDialog.None) }
    val scrollState = rememberScrollState()
    val targetGroups = remember(config.targets) { groupTargets(config.targets) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .verticalScrollbar(scrollState)
            .padding(start = 16.dp, end = 16.dp, bottom = 16.dp)
    ) {
        Text(
            text = stringResource(R.string.home_tab_settings),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 4.dp, end = 4.dp, top = 18.dp, bottom = 8.dp)
                .semantics { heading() }
        )

        SettingsGroup(title = stringResource(R.string.settab_group_scan)) {
            SettingsLinkRow(
                title = stringResource(R.string.title_ip_ranges),
                subtitle = rangesSummary(targetGroups),
                value = stringResource(R.string.ipranges_count, config.targets.size),
                onClick = { onNavigate(MainDestination.IpRanges) }
            )
            CardDivider()
            SettingsLinkRow(
                title = stringResource(R.string.settab_source_title),
                subtitle = stringResource(sourceSummary(config.source)),
                value = stringResource(sourceShortLabel(config.source)),
                onClick = { dialog = SettingsTabDialog.Source }
            )
            CardDivider()
            val modeInfo = modeStatus(config.mode, rotationState)
            SettingsLinkRow(
                title = stringResource(R.string.settab_mode_title),
                subtitle = stringResource(modeInfo.textRes),
                subtitleColor = modeInfo.color,
                value = stringResource(modeShortLabel(config.mode)),
                onClick = { dialog = SettingsTabDialog.Mode }
            )
            if (config.mode == IpRotationMode.ASSIST_AIRPLANE && !rotationState.assistantReady) {
                CardDivider()
                SettingsLinkRow(
                    title = stringResource(R.string.settab_assistant_set),
                    subtitle = stringResource(R.string.settab_assistant_set_summary),
                    onClick = { onAction(MainAction.OpenAssistantSettings) }
                )
            }
            CardDivider()
            SettingsLinkRow(
                title = stringResource(R.string.settab_timing_title),
                subtitle = if (config.maxAttempts == 0) {
                    stringResource(R.string.settab_timing_summary_unlimited, config.offSeconds, config.waitSeconds)
                } else {
                    stringResource(
                        R.string.settab_timing_summary,
                        config.offSeconds,
                        config.waitSeconds,
                        config.maxAttempts
                    )
                },
                onClick = { dialog = SettingsTabDialog.Timing }
            )
        }

        SettingsGroup(title = stringResource(R.string.settab_group_auto)) {
            SettingsToggleRow(
                title = stringResource(R.string.settab_auto_connect),
                subtitle = stringResource(R.string.settab_auto_connect_summary),
                checked = config.connectXrayOnMatch,
                onCheckedChange = {
                    onAction(MainAction.UpdateIpRotationConfig(config.copy(connectXrayOnMatch = it)))
                }
            )
            CardDivider()
            SettingsToggleRow(
                title = stringResource(R.string.settab_auto_share),
                subtitle = stringResource(R.string.settab_auto_share_summary),
                checked = config.shareWifiAfterConnect,
                onCheckedChange = {
                    onAction(MainAction.UpdateIpRotationConfig(config.copy(shareWifiAfterConnect = it)))
                }
            )
            CardDivider()
            SettingsToggleRow(
                title = stringResource(R.string.settab_auto_exit),
                subtitle = stringResource(R.string.settab_auto_exit_summary),
                checked = config.exitAppWhenDone,
                onCheckedChange = {
                    onAction(MainAction.UpdateIpRotationConfig(config.copy(exitAppWhenDone = it)))
                }
            )
        }

        SettingsGroup(title = stringResource(R.string.title_share_wifi)) {
            SettingsLinkRow(
                title = stringResource(R.string.home_share_title),
                subtitle = stringResource(R.string.settab_share_summary),
                value = stringResource(R.string.settab_share_value),
                onClick = { onNavigate(MainDestination.ShareWifi) }
            )
        }

        SettingsGroup(title = stringResource(R.string.settab_group_xray)) {
            SettingsLinkRow(
                title = stringResource(R.string.settab_xray_settings),
                subtitle = stringResource(R.string.settab_xray_settings_summary),
                onClick = { onNavigate(MainDestination.Settings) }
            )
            CardDivider()
            SettingsLinkRow(
                title = stringResource(R.string.settab_routing),
                subtitle = stringResource(R.string.settab_routing_summary),
                onClick = { onNavigate(MainDestination.Routing) }
            )
            CardDivider()
            SettingsLinkRow(
                title = stringResource(R.string.settab_per_app),
                subtitle = stringResource(R.string.settab_per_app_summary),
                onClick = { onNavigate(MainDestination.PerAppProxy) }
            )
            CardDivider()
            SettingsLinkRow(
                title = stringResource(R.string.settab_subscriptions),
                subtitle = stringResource(R.string.settab_subscriptions_summary),
                onClick = { onNavigate(MainDestination.Subscriptions) }
            )
            CardDivider()
            SettingsLinkRow(
                title = stringResource(R.string.settab_logcat),
                subtitle = stringResource(R.string.title_logcat),
                onClick = { onNavigate(MainDestination.Logcat) }
            )
        }

        SettingsGroup(title = stringResource(R.string.settab_group_other)) {
            SettingsLinkRow(
                title = stringResource(R.string.settab_root_title),
                subtitle = stringResource(R.string.settab_root_summary),
                value = stringResource(
                    when (rotationState.rootAvailable) {
                        null -> R.string.settab_root_unknown
                        true -> R.string.settab_root_yes
                        false -> R.string.settab_root_no
                    }
                ),
                onClick = { onAction(MainAction.CheckRoot) }
            )
            CardDivider()
            SettingsLinkRow(
                title = stringResource(R.string.settab_about),
                subtitle = stringResource(R.string.settab_about_summary),
                onClick = { onNavigate(MainDestination.About) }
            )
        }
    }

    when (dialog) {
        SettingsTabDialog.None -> Unit
        SettingsTabDialog.Source -> SelectListDialog(
            options = IpSource.entries,
            optionText = { stringResource(sourceOptionLabel(it)) },
            onSelected = { source ->
                dialog = SettingsTabDialog.None
                if (source != config.source) {
                    onAction(MainAction.UpdateIpRotationConfig(config.copy(source = source)))
                }
            },
            onDismiss = { dialog = SettingsTabDialog.None },
            title = stringResource(R.string.settab_source_title),
            selectedOption = config.source,
            showRadio = true
        )

        SettingsTabDialog.Mode -> SelectListDialog(
            options = IpRotationMode.entries,
            optionText = { stringResource(modeOptionLabel(it)) },
            onSelected = { mode ->
                dialog = SettingsTabDialog.None
                if (mode != config.mode) {
                    onAction(MainAction.UpdateIpRotationConfig(config.copy(mode = mode)))
                }
            },
            onDismiss = { dialog = SettingsTabDialog.None },
            title = stringResource(R.string.settab_mode_title),
            selectedOption = config.mode,
            showRadio = true
        )

        SettingsTabDialog.Timing -> TimingDialog(
            config = config,
            onConfirm = { updated ->
                dialog = SettingsTabDialog.None
                if (updated != config) onAction(MainAction.UpdateIpRotationConfig(updated))
            },
            onDismiss = { dialog = SettingsTabDialog.None }
        )
    }
}

/** "10.30–10.50 · 10.110–10.121 · …": runs collapsed, other patterns listed, at most a few parts. */
@Composable
private fun rangesSummary(groups: List<TargetGroup>): String {
    if (groups.isEmpty()) return stringResource(R.string.settab_ranges_empty)
    val parts = mutableListOf<String>()
    for (group in groups) {
        when (group) {
            is TargetGroup.Run -> parts.add(
                stringResource(R.string.settab_ranges_run, group.patterns.first(), group.patterns.last())
            )

            is TargetGroup.Other -> parts.addAll(group.patterns)
        }
    }
    val summary = parts.take(SUMMARY_MAX_PARTS).joinToString(separator = stringResource(R.string.settab_summary_separator))
    return if (parts.size > SUMMARY_MAX_PARTS) stringResource(R.string.settab_summary_more, summary) else summary
}

private data class ModeStatus(@StringRes val textRes: Int, val color: Color?)

@Composable
private fun modeStatus(mode: IpRotationMode, state: IpRotationState): ModeStatus = when (mode) {
    IpRotationMode.ASSIST_AIRPLANE -> if (state.assistantReady) {
        ModeStatus(R.string.settab_assistant_ready, statusOkColor())
    } else {
        ModeStatus(R.string.settab_assistant_not_ready, statusWarnColor())
    }

    IpRotationMode.ROOT_DATA, IpRotationMode.ROOT_AIRPLANE -> when (state.rootAvailable) {
        true -> ModeStatus(R.string.settab_mode_root_ok, statusOkColor())
        false -> ModeStatus(R.string.settab_mode_root_missing, statusWarnColor())
        null -> ModeStatus(R.string.settab_mode_root_unknown, null)
    }
}

@StringRes
private fun sourceOptionLabel(source: IpSource): Int = when (source) {
    IpSource.MOBILE_INTERFACE -> R.string.settab_source_mobile
    IpSource.PUBLIC -> R.string.settab_source_public
}

@StringRes
private fun sourceShortLabel(source: IpSource): Int = when (source) {
    IpSource.MOBILE_INTERFACE -> R.string.settab_source_mobile_short
    IpSource.PUBLIC -> R.string.settab_source_public
}

@StringRes
private fun sourceSummary(source: IpSource): Int = when (source) {
    IpSource.MOBILE_INTERFACE -> R.string.settab_source_mobile_summary
    IpSource.PUBLIC -> R.string.settab_source_public_summary
}

@StringRes
private fun modeOptionLabel(mode: IpRotationMode): Int = when (mode) {
    IpRotationMode.ASSIST_AIRPLANE -> R.string.settab_mode_assist
    IpRotationMode.ROOT_DATA -> R.string.settab_mode_root_data
    IpRotationMode.ROOT_AIRPLANE -> R.string.settab_mode_root_airplane
}

@StringRes
private fun modeShortLabel(mode: IpRotationMode): Int = when (mode) {
    IpRotationMode.ASSIST_AIRPLANE -> R.string.settab_mode_assist_short
    IpRotationMode.ROOT_DATA -> R.string.settab_mode_root_data_short
    IpRotationMode.ROOT_AIRPLANE -> R.string.settab_mode_root_airplane_short
}

/** Group title above a rounded card holding the group's rows. */
@Composable
private fun SettingsGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 4.dp, end = 4.dp, top = 16.dp, bottom = 8.dp)
            .semantics { heading() }
    )
    val shape = RoundedCornerShape(18.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape),
        content = content
    )
}

@Composable
private fun CardDivider() {
    HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
}

@Composable
private fun RowTexts(
    title: String,
    subtitle: String?,
    subtitleColor: Color?,
    modifier: Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface
        )
        if (!subtitle.isNullOrEmpty()) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = subtitleColor ?: MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** Navigation/action row: one button node whose name is the merged title, subtitle and value. */
@Composable
private fun SettingsLinkRow(
    title: String,
    onClick: () -> Unit,
    subtitle: String? = null,
    value: String? = null,
    subtitleColor: Color? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = RowMinHeight)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        RowTexts(title = title, subtitle = subtitle, subtitleColor = subtitleColor, modifier = Modifier.weight(1f))
        if (!value.isNullOrEmpty()) {
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.End,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 150.dp)
            )
        }
        Icon(
            painter = painterResource(R.drawable.ic_chevron_right_24dp),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp)
        )
    }
}

/** Toggle row: the whole row is one switch node; the Switch itself is not separately focusable. */
@Composable
private fun SettingsToggleRow(
    title: String,
    subtitle: String?,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = RowMinHeight)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(start = 16.dp, end = 14.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        RowTexts(title = title, subtitle = subtitle, subtitleColor = null, modifier = Modifier.weight(1f))
        Switch(
            checked = checked,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = MaterialTheme.colorScheme.onSecondary,
                checkedTrackColor = MaterialTheme.colorScheme.secondary
            )
        )
    }
}

@Composable
private fun TimingDialog(
    config: IpRotationConfig,
    onConfirm: (IpRotationConfig) -> Unit,
    onDismiss: () -> Unit,
) {
    var off by rememberSaveable { mutableStateOf(config.offSeconds.toString()) }
    var wait by rememberSaveable { mutableStateOf(config.waitSeconds.toString()) }
    var attempts by rememberSaveable { mutableStateOf(config.maxAttempts.toString()) }
    val updated = timingConfigOrNull(config, off, wait, attempts)
    val secondsError = stringResource(R.string.settab_timing_error_range, TIMING_MIN_SECONDS, TIMING_MAX_VALUE)
    val attemptsError = stringResource(R.string.settab_timing_error_range, TIMING_MIN_ATTEMPTS, TIMING_MAX_VALUE)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settab_timing_title)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .imePadding(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TimingField(
                    label = stringResource(R.string.settab_timing_off_label),
                    value = off,
                    onValueChange = { off = it },
                    error = if (parseTimingValue(off, TIMING_MIN_SECONDS) == null) secondsError else null,
                    imeAction = ImeAction.Next
                )
                TimingField(
                    label = stringResource(R.string.settab_timing_wait_label),
                    value = wait,
                    onValueChange = { wait = it },
                    error = if (parseTimingValue(wait, TIMING_MIN_SECONDS) == null) secondsError else null,
                    imeAction = ImeAction.Next
                )
                TimingField(
                    label = stringResource(R.string.settab_timing_max_label),
                    value = attempts,
                    onValueChange = { attempts = it },
                    error = if (parseTimingValue(attempts, TIMING_MIN_ATTEMPTS) == null) attemptsError else null,
                    imeAction = ImeAction.Done
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { updated?.let(onConfirm) }, enabled = updated != null) {
                Text(stringResource(R.string.action_ok))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
        containerColor = MaterialTheme.colorScheme.surface
    )
}

@Composable
private fun TimingField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    error: String?,
    imeAction: ImeAction,
) {
    OutlinedTextField(
        value = value,
        onValueChange = { text -> onValueChange(text.filter { it in '0'..'9' }.take(4)) },
        label = { Text(label) },
        isError = error != null,
        supportingText = error?.let { { Text(it) } },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = imeAction),
        modifier = Modifier.fillMaxWidth()
    )
}

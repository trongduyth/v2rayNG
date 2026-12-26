package com.v2ray.ang.ui.iprotation

import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.R
import com.v2ray.ang.iprotator.IpPatternMatcher
import com.v2ray.ang.iprotator.IpRotationManager
import com.v2ray.ang.ui.mobile.base.BaseComponentActivity
import com.v2ray.ang.ui.mobile.compose.AppTopBar
import com.v2ray.ang.ui.mobile.compose.ConfirmDialog
import com.v2ray.ang.ui.mobile.compose.verticalScrollbar

/** Edits the target IP list used by the 4G IP rotation (opened from the IP rotation settings). */
class IpRangesActivity : BaseComponentActivity() {
    private val viewModel: IpRangesViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        IpRotationManager.init(applicationContext)
        viewModel.initialize(
            saved = IpRotationManager.config.value.targets,
            defaults = IpPatternMatcher.DEFAULT_TARGETS,
        )
    }

    @Composable
    override fun ScreenContent() {
        val state by viewModel.uiState.collectAsStateWithLifecycle()
        LaunchedEffect(state.closed) {
            if (state.closed) finish()
        }
        IpRangesScreen(state = state, onAction = viewModel::onAction)
    }
}

@Composable
internal fun IpRangesScreen(
    state: IpRangesUiState,
    onAction: (IpRangesAction) -> Unit,
) {
    BackHandler(enabled = !state.closed) { onAction(IpRangesAction.RequestClose) }

    Scaffold(
        topBar = {
            AppTopBar(
                title = stringResource(R.string.title_ip_ranges),
                onBackClick = { onAction(IpRangesAction.RequestClose) },
                actions = { CountChip(count = state.targets.size) }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .imePadding()
        ) {
            val scrollState = rememberScrollState()
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(scrollState)
                    .verticalScrollbar(scrollState)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                HelpCard()
                InputSection(input = state.input, error = state.inputError, onAction = onAction)
                if (state.groups.isEmpty()) {
                    Text(
                        text = stringResource(R.string.ipranges_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                state.groups.forEach { group ->
                    key(group.stableKey()) {
                        TargetGroupSection(
                            group = group,
                            onRemove = { pattern -> onAction(IpRangesAction.Remove(pattern)) }
                        )
                    }
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = { onAction(IpRangesAction.ResetDefaults) },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 52.dp)
                ) {
                    Text(text = stringResource(R.string.ipranges_reset), textAlign = TextAlign.Center)
                }
                Button(
                    onClick = { onAction(IpRangesAction.Save) },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 52.dp)
                ) {
                    Text(text = stringResource(R.string.ipranges_save), fontWeight = FontWeight.Bold)
                }
            }
        }
    }

    if (state.confirmDiscard) {
        ConfirmDialog(
            title = stringResource(R.string.ipranges_discard_title),
            message = stringResource(R.string.ipranges_discard_message),
            confirmText = stringResource(R.string.ipranges_discard_confirm),
            dismissText = stringResource(R.string.action_cancel),
            onConfirm = { onAction(IpRangesAction.ConfirmDiscard) },
            onDismiss = { onAction(IpRangesAction.DismissDiscard) }
        )
    }
}

@Composable
private fun CountChip(count: Int) {
    Text(
        text = stringResource(R.string.ipranges_count, count),
        style = MaterialTheme.typography.labelLarge,
        fontFamily = FontFamily.Monospace,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .padding(end = 12.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(horizontal = 10.dp, vertical = 4.dp)
    )
}

/** Explains the four supported pattern forms in one wrapped sentence. */
@Composable
private fun HelpCard() {
    val separator = stringResource(R.string.settab_summary_separator)
    val items = listOf(
        stringResource(R.string.ipranges_help_two_example) to stringResource(R.string.ipranges_help_two),
        stringResource(R.string.ipranges_help_wildcard_example) to stringResource(R.string.ipranges_help_wildcard),
        stringResource(R.string.ipranges_help_prefix_example) to stringResource(R.string.ipranges_help_prefix),
        stringResource(R.string.ipranges_help_exact_example) to stringResource(R.string.ipranges_help_exact),
    )
    val exampleStyle = SpanStyle(fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
    val text = buildAnnotatedString {
        items.forEachIndexed { index, (example, meaning) ->
            if (index > 0) append(separator)
            withStyle(exampleStyle) { append(example) }
            append(" ")
            append(meaning)
        }
    }
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(horizontal = 14.dp, vertical = 12.dp)
    )
}

@Composable
private fun InputSection(
    input: String,
    error: IpRangeInputError?,
    onAction: (IpRangesAction) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = input,
                onValueChange = { onAction(IpRangesAction.InputChanged(it)) },
                label = { Text(stringResource(R.string.ipranges_input_label)) },
                placeholder = {
                    Text(text = stringResource(R.string.ipranges_input_hint), fontFamily = FontFamily.Monospace)
                },
                singleLine = true,
                isError = error != null,
                textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
                keyboardOptions = KeyboardOptions(
                    autoCorrectEnabled = false,
                    keyboardType = KeyboardType.Ascii,
                    imeAction = ImeAction.Done
                ),
                keyboardActions = KeyboardActions(onDone = { onAction(IpRangesAction.Add) }),
                modifier = Modifier.weight(1f)
            )
            Button(
                onClick = { onAction(IpRangesAction.Add) },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.heightIn(min = 56.dp)
            ) {
                Text(text = stringResource(R.string.ipranges_add), fontWeight = FontWeight.Bold)
            }
        }
        if (error != null) {
            Text(
                text = inputErrorText(error),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
            )
        }
    }
}

@Composable
private fun inputErrorText(error: IpRangeInputError): String = when (error) {
    IpRangeInputError.Empty -> stringResource(R.string.ipranges_error_empty)
    is IpRangeInputError.Invalid -> stringResource(
        R.string.ipranges_error_invalid,
        error.patterns.joinToString(separator = stringResource(R.string.settab_summary_separator))
    )

    IpRangeInputError.AlreadyAdded -> stringResource(R.string.ipranges_error_duplicate)
    IpRangeInputError.NoTargets -> stringResource(R.string.ipranges_error_no_targets)
}

private fun TargetGroup.stableKey(): String = when (this) {
    is TargetGroup.Run -> "run:${patterns.first()}"
    is TargetGroup.Other -> "other"
}

@Composable
private fun groupTitle(group: TargetGroup): String = when (group) {
    is TargetGroup.Run -> {
        val first = group.patterns.first()
        val last = group.patterns.last()
        val missing = group.missing
        if (missing == null) {
            stringResource(R.string.ipranges_run_title, first, last)
        } else {
            stringResource(R.string.ipranges_run_title_gap, first, last, "${group.firstOctet}.$missing")
        }
    }

    is TargetGroup.Other -> stringResource(R.string.ipranges_group_other)
}

@Composable
private fun TargetGroupSection(
    group: TargetGroup,
    onRemove: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .semantics(mergeDescendants = true) { heading() },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = groupTitle(group),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = stringResource(R.string.ipranges_count, group.patterns.size),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        ChipFlow(modifier = Modifier.fillMaxWidth()) {
            group.patterns.forEach { pattern ->
                key(pattern) {
                    TargetChip(pattern = pattern, onRemove = { onRemove(pattern) })
                }
            }
        }
    }
}

/** One target; the whole chip is a single "remove" button with the pattern in its name. */
@Composable
private fun TargetChip(pattern: String, onRemove: () -> Unit) {
    val removeLabel = stringResource(R.string.ipranges_remove, pattern)
    val shape = RoundedCornerShape(8.dp)
    Row(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
            .clickable(role = Role.Button, onClick = onRemove)
            .semantics { contentDescription = removeLabel }
            .heightIn(min = 32.dp)
            .padding(start = 10.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = pattern,
            style = MaterialTheme.typography.bodyMedium,
            fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.clearAndSetSemantics { }
        )
        Icon(
            painter = painterResource(R.drawable.ic_close_24dp),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(14.dp)
        )
    }
}

/**
 * Wraps chips onto as many lines as needed. A plain [Layout] keeps this on stable APIs; the
 * vertical gap comes from each chip's minimum touch-target height.
 */
@Composable
private fun ChipFlow(
    modifier: Modifier = Modifier,
    spacing: Dp = 6.dp,
    content: @Composable () -> Unit,
) {
    Layout(content = content, modifier = modifier) { measurables, constraints ->
        val gap = spacing.roundToPx()
        val childConstraints = constraints.copy(minWidth = 0, minHeight = 0)
        val placeables = measurables.map { it.measure(childConstraints) }
        val positions = ArrayList<IntOffset>(placeables.size)
        var x = 0
        var y = 0
        var lineHeight = 0
        var contentWidth = 0
        for (placeable in placeables) {
            if (x > 0 && x + placeable.width > constraints.maxWidth) {
                x = 0
                y += lineHeight
                lineHeight = 0
            }
            positions.add(IntOffset(x, y))
            contentWidth = maxOf(contentWidth, x + placeable.width)
            x += placeable.width + gap
            lineHeight = maxOf(lineHeight, placeable.height)
        }
        val width = contentWidth.coerceIn(constraints.minWidth, constraints.maxWidth)
        val height = (y + lineHeight).coerceIn(constraints.minHeight, constraints.maxHeight)
        layout(width, height) {
            placeables.forEachIndexed { index, placeable -> placeable.placeRelative(positions[index]) }
        }
    }
}

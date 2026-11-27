package com.v2ray.ang.ui.iprotation

import androidx.lifecycle.ViewModel
import com.v2ray.ang.iprotator.IpPatternMatcher
import com.v2ray.ang.iprotator.IpRotationManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Why the input box (or the list, on save) was rejected. */
internal sealed interface IpRangeInputError {
    data object Empty : IpRangeInputError
    data class Invalid(val patterns: List<String>) : IpRangeInputError
    data object AlreadyAdded : IpRangeInputError
    data object NoTargets : IpRangeInputError
}

internal data class IpRangesUiState(
    /** Edited target list, in the order it will be saved. */
    val targets: List<String> = emptyList(),
    /** [targets] grouped for display, see [groupTargets]. */
    val groups: List<TargetGroup> = emptyList(),
    val input: String = "",
    val inputError: IpRangeInputError? = null,
    /** True when [targets] differs from the persisted list. */
    val dirty: Boolean = false,
    val confirmDiscard: Boolean = false,
    /** Set once the screen must finish (saved or changes discarded). */
    val closed: Boolean = false,
)

internal sealed interface IpRangesAction {
    data class InputChanged(val text: String) : IpRangesAction
    data object Add : IpRangesAction
    data class Remove(val pattern: String) : IpRangesAction
    data object ResetDefaults : IpRangesAction
    data object Save : IpRangesAction
    data object RequestClose : IpRangesAction
    data object ConfirmDiscard : IpRangesAction
    data object DismissDiscard : IpRangesAction
}

/**
 * Edits the target IP list of [IpRotationManager]. Changes stay local until [IpRangesAction.Save].
 *
 * [persistTargets] is replaceable for JVM tests; the default writes through the rotation manager,
 * which owns the persisted [com.v2ray.ang.iprotator.IpRotationConfig].
 */
internal class IpRangesViewModel(
    private val persistTargets: (List<String>) -> Unit = { targets ->
        IpRotationManager.updateConfig(IpRotationManager.config.value.copy(targets = targets))
    },
) : ViewModel() {

    private val _uiState = MutableStateFlow(IpRangesUiState())
    val uiState: StateFlow<IpRangesUiState> = _uiState.asStateFlow()

    private var savedTargets: List<String> = emptyList()
    private var defaultTargets: List<String> = emptyList()
    private var initialized = false

    /** Loads the persisted list once; later calls (activity recreation) keep the current edits. */
    fun initialize(saved: List<String>, defaults: List<String>) {
        if (initialized) return
        initialized = true
        savedTargets = saved.distinct()
        defaultTargets = defaults.distinct()
        _uiState.value = IpRangesUiState(targets = savedTargets, groups = groupTargets(savedTargets))
    }

    fun onAction(action: IpRangesAction) {
        when (action) {
            is IpRangesAction.InputChanged -> _uiState.update { it.copy(input = action.text, inputError = null) }
            IpRangesAction.Add -> addFromInput()
            is IpRangesAction.Remove -> setTargets(_uiState.value.targets - action.pattern)
            IpRangesAction.ResetDefaults -> setTargets(defaultTargets)
            IpRangesAction.Save -> save()
            IpRangesAction.RequestClose -> _uiState.update {
                if (it.dirty) it.copy(confirmDiscard = true) else it.copy(closed = true)
            }

            IpRangesAction.ConfirmDiscard -> _uiState.update { it.copy(confirmDiscard = false, closed = true) }
            IpRangesAction.DismissDiscard -> _uiState.update { it.copy(confirmDiscard = false) }
        }
    }

    /** Accepts several patterns separated by comma, semicolon or whitespace; skips ones already listed. */
    private fun addFromInput() {
        val state = _uiState.value
        val tokens = IpPatternMatcher.parse(state.input)
        if (tokens.isEmpty()) {
            _uiState.update { it.copy(inputError = IpRangeInputError.Empty) }
            return
        }
        val invalid = tokens.filterNot { IpPatternMatcher.isValid(it) }
        if (invalid.isNotEmpty()) {
            _uiState.update { it.copy(inputError = IpRangeInputError.Invalid(invalid)) }
            return
        }
        val added = tokens.filterNot { it in state.targets }
        if (added.isEmpty()) {
            _uiState.update { it.copy(inputError = IpRangeInputError.AlreadyAdded) }
            return
        }
        setTargets(state.targets + added, clearInput = true)
    }

    private fun setTargets(targets: List<String>, clearInput: Boolean = false) {
        val distinct = targets.distinct()
        _uiState.update {
            it.copy(
                targets = distinct,
                groups = groupTargets(distinct),
                input = if (clearInput) "" else it.input,
                inputError = null,
                dirty = distinct != savedTargets,
            )
        }
    }

    private fun save() {
        val targets = _uiState.value.targets
        if (targets.isEmpty()) {
            _uiState.update { it.copy(inputError = IpRangeInputError.NoTargets) }
            return
        }
        persistTargets(targets)
        savedTargets = targets
        _uiState.update { it.copy(dirty = false, closed = true) }
    }
}

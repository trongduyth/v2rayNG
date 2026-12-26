package com.v2ray.ang.ui.iprotation

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class IpRangesViewModelTest {

    private val saved = listOf("10.30", "10.31")
    private val defaults = listOf("10.30", "10.31", "10.32")
    private val persisted = mutableListOf<List<String>>()

    private fun viewModel(): IpRangesViewModel =
        IpRangesViewModel(persistTargets = { persisted.add(it) }).apply { initialize(saved, defaults) }

    @Test
    fun initialStateShowsSavedTargets() {
        val state = viewModel().uiState.value

        assertEquals(saved, state.targets)
        assertEquals(listOf(TargetGroup.Run(10, 30, 31, null, saved)), state.groups)
        assertEquals("", state.input)
        assertNull(state.inputError)
        assertFalse(state.dirty)
        assertFalse(state.confirmDiscard)
        assertFalse(state.closed)
    }

    @Test
    fun initializeAgainKeepsEdits() {
        val viewModel = viewModel()
        viewModel.onAction(IpRangesAction.Remove("10.31"))

        viewModel.initialize(saved, defaults)

        assertEquals(listOf("10.30"), viewModel.uiState.value.targets)
        assertTrue(viewModel.uiState.value.dirty)
    }

    @Test
    fun addAcceptsSeveralPatternsAndSkipsListedOnes() {
        val viewModel = viewModel()
        viewModel.onAction(IpRangesAction.InputChanged("10.122, 113.22.* 10.30"))

        viewModel.onAction(IpRangesAction.Add)

        val state = viewModel.uiState.value
        assertEquals(listOf("10.30", "10.31", "10.122", "113.22.*"), state.targets)
        assertEquals("", state.input)
        assertNull(state.inputError)
        assertTrue(state.dirty)
    }

    @Test
    fun addRejectsInvalidPatternsAndKeepsInput() {
        val viewModel = viewModel()
        viewModel.onAction(IpRangesAction.InputChanged("10.122 10.300 abc"))

        viewModel.onAction(IpRangesAction.Add)

        val state = viewModel.uiState.value
        assertEquals(IpRangeInputError.Invalid(listOf("10.300", "abc")), state.inputError)
        assertEquals(saved, state.targets)
        assertEquals("10.122 10.300 abc", state.input)
        assertFalse(state.dirty)
    }

    @Test
    fun addRejectsEmptyInput() {
        val viewModel = viewModel()
        viewModel.onAction(IpRangesAction.InputChanged(" , ; "))

        viewModel.onAction(IpRangesAction.Add)

        assertEquals(IpRangeInputError.Empty, viewModel.uiState.value.inputError)
        assertEquals(saved, viewModel.uiState.value.targets)
    }

    @Test
    fun addRejectsPatternsAlreadyListed() {
        val viewModel = viewModel()
        viewModel.onAction(IpRangesAction.InputChanged("10.31"))

        viewModel.onAction(IpRangesAction.Add)

        assertEquals(IpRangeInputError.AlreadyAdded, viewModel.uiState.value.inputError)
        assertEquals(saved, viewModel.uiState.value.targets)
        assertFalse(viewModel.uiState.value.dirty)
    }

    @Test
    fun editingInputClearsError() {
        val viewModel = viewModel()
        viewModel.onAction(IpRangesAction.Add)

        viewModel.onAction(IpRangesAction.InputChanged("10.1"))

        assertNull(viewModel.uiState.value.inputError)
        assertEquals("10.1", viewModel.uiState.value.input)
    }

    @Test
    fun removeAndResetDefaultsTrackDirtyAgainstSavedList() {
        val viewModel = viewModel()

        viewModel.onAction(IpRangesAction.Remove("10.31"))
        assertEquals(listOf("10.30"), viewModel.uiState.value.targets)
        assertTrue(viewModel.uiState.value.dirty)

        viewModel.onAction(IpRangesAction.ResetDefaults)
        assertEquals(defaults, viewModel.uiState.value.targets)
        assertTrue(viewModel.uiState.value.dirty)

        viewModel.onAction(IpRangesAction.Remove("10.32"))
        assertEquals(saved, viewModel.uiState.value.targets)
        assertFalse(viewModel.uiState.value.dirty)
    }

    @Test
    fun saveWritesTargetsAndCloses() {
        val viewModel = viewModel()
        viewModel.onAction(IpRangesAction.Remove("10.31"))

        viewModel.onAction(IpRangesAction.Save)

        assertEquals(listOf(listOf("10.30")), persisted)
        assertFalse(viewModel.uiState.value.dirty)
        assertTrue(viewModel.uiState.value.closed)
    }

    @Test
    fun saveRefusesEmptyList() {
        val viewModel = viewModel()
        viewModel.onAction(IpRangesAction.Remove("10.30"))
        viewModel.onAction(IpRangesAction.Remove("10.31"))

        viewModel.onAction(IpRangesAction.Save)

        assertTrue(persisted.isEmpty())
        assertEquals(IpRangeInputError.NoTargets, viewModel.uiState.value.inputError)
        assertFalse(viewModel.uiState.value.closed)
    }

    @Test
    fun closeWithoutChangesClosesImmediately() {
        val viewModel = viewModel()

        viewModel.onAction(IpRangesAction.RequestClose)

        assertTrue(viewModel.uiState.value.closed)
        assertFalse(viewModel.uiState.value.confirmDiscard)
    }

    @Test
    fun closeWithChangesAsksBeforeDiscarding() {
        val viewModel = viewModel()
        viewModel.onAction(IpRangesAction.Remove("10.31"))

        viewModel.onAction(IpRangesAction.RequestClose)
        assertTrue(viewModel.uiState.value.confirmDiscard)
        assertFalse(viewModel.uiState.value.closed)

        viewModel.onAction(IpRangesAction.DismissDiscard)
        assertFalse(viewModel.uiState.value.confirmDiscard)
        assertFalse(viewModel.uiState.value.closed)

        viewModel.onAction(IpRangesAction.RequestClose)
        viewModel.onAction(IpRangesAction.ConfirmDiscard)
        assertTrue(viewModel.uiState.value.closed)
        assertTrue(persisted.isEmpty())
    }
}

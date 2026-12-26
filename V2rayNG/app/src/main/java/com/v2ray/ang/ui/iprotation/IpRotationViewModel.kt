package com.v2ray.ang.ui.iprotation

import android.app.Application
import androidx.lifecycle.viewModelScope
import com.v2ray.ang.R
import com.v2ray.ang.extension.delay
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.SessionTraffic
import com.v2ray.ang.handler.SessionTrafficTracker
import com.v2ray.ang.iprotator.IpRotationConfig
import com.v2ray.ang.iprotator.IpRotationManager
import com.v2ray.ang.iprotator.IpRotationState
import com.v2ray.ang.vm.BaseViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/** Selected Xray server as shown on the IP rotation tab. */
data class SelectedServerInfo(val name: String, val typeLabel: String)

/** User intents of the IP rotation tab and its settings. */
sealed interface IpRotationAction {
    data class Start(val connectXray: Boolean) : IpRotationAction
    data object Stop : IpRotationAction
    data object RefreshStatus : IpRotationAction
    data class UpdateConfig(val config: IpRotationConfig) : IpRotationAction
    data object OpenAssistantSettings : IpRotationAction
    data object CheckRoot : IpRotationAction
    data object DismissOutcome : IpRotationAction
    data object ToggleXray : IpRotationAction
    data object TestDelay : IpRotationAction
}

/** State of the IP rotation tab; kept apart from MainViewModel so upstream updates merge cleanly. */
class IpRotationViewModel(application: Application) : BaseViewModel(application) {
    init {
        IpRotationManager.init(application)
    }

    val rotationState: StateFlow<IpRotationState> = IpRotationManager.state
    val rotationConfig: StateFlow<IpRotationConfig> = IpRotationManager.config

    private val _sessionTraffic = MutableStateFlow<SessionTraffic?>(null)
    val sessionTraffic: StateFlow<SessionTraffic?> = _sessionTraffic.asStateFlow()

    private val _selectedServer = MutableStateFlow<SelectedServerInfo?>(null)
    val selectedServer: StateFlow<SelectedServerInfo?> = _selectedServer.asStateFlow()

    private var trafficJob: Job? = null
    private var selectedServerJob: Job? = null

    /** Samples this session's traffic once per second while [running] is true. Later calls are no-ops. */
    fun trackService(running: Flow<Boolean>) {
        if (trafficJob != null) return
        trafficJob = viewModelScope.launch(Dispatchers.IO) {
            var seenRunning = false
            running.distinctUntilChanged().collectLatest { isRunning ->
                if (isRunning) {
                    seenRunning = true
                } else if (!seenRunning) {
                    // The first value only means "the service has not answered yet": clearing the stored
                    // baseline now would reset the totals of a session that is still running.
                    delay(SERVICE_REPLY_GRACE_MS)
                }
                SessionTrafficTracker.onServiceRunning(isRunning)
                if (!isRunning) {
                    _sessionTraffic.value = null
                    return@collectLatest
                }
                while (true) {
                    _sessionTraffic.value = SessionTrafficTracker.sample()
                    delay(SESSION_TRAFFIC_INTERVAL_MS)
                }
            }
        }
    }

    fun refreshSelectedServer(guid: String?) {
        selectedServerJob?.cancel()
        selectedServerJob = viewModelScope.launch(Dispatchers.IO) {
            val profile = guid?.let { MmkvManager.decodeServerConfig(it) }
            _selectedServer.value = profile?.let {
                SelectedServerInfo(name = it.remarks, typeLabel = it.configType.name)
            }
        }
    }

    fun checkRoot() {
        viewModelScope.launch {
            if (IpRotationManager.checkRoot()) toastSuccess(R.string.home_root_ok) else toastError(R.string.home_root_none)
        }
    }

    private companion object {
        const val SERVICE_REPLY_GRACE_MS = 3_000L
        const val SESSION_TRAFFIC_INTERVAL_MS = 1_000L
    }
}

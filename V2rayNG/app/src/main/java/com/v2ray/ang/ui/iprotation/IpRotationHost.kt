package com.v2ray.ang.ui.iprotation

import android.app.Activity
import android.content.Intent
import android.net.VpnService
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.v2ray.ang.R
import com.v2ray.ang.extension.delay
import com.v2ray.ang.extension.toast
import com.v2ray.ang.handler.SettingsManager
import com.v2ray.ang.iprotator.IpRotationManager
import com.v2ray.ang.iprotator.IpRotationOutcome
import com.v2ray.ang.ui.mobile.main.MainAction
import com.v2ray.ang.ui.mobile.main.MainStatus
import com.v2ray.ang.vm.MainViewModel
import kotlinx.coroutines.flow.map

private const val EXIT_AFTER_MATCH_MS = 2_500L

private enum class HostTab(@DrawableRes val iconRes: Int, @StringRes val labelRes: Int) {
    IpRotation(R.drawable.ic_radar_24dp, R.string.tab_ip_rotation),
    V2rayNG(R.drawable.ic_shield_24dp, R.string.tab_v2rayng),
}

/**
 * Two bottom tabs: the 4G IP rotation and the unmodified v2rayNG main screen ([v2rayNG]).
 * Everything the rotation needs from the activity lives here, so MainActivity only wraps its content.
 */
@Composable
fun IpRotationHost(
    mainViewModel: MainViewModel,
    onMainAction: (MainAction) -> Unit,
    v2rayNG: @Composable () -> Unit,
) {
    val viewModel: IpRotationViewModel = viewModel()
    val context = LocalContext.current
    val mainState by mainViewModel.uiState.collectAsStateWithLifecycle()
    val rotation by viewModel.rotationState.collectAsStateWithLifecycle()
    val config by viewModel.rotationConfig.collectAsStateWithLifecycle()
    var currentTab by rememberSaveable { mutableStateOf(HostTab.IpRotation) }
    var showSettings by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(viewModel, mainViewModel) {
        viewModel.trackService(mainViewModel.uiState.map { it.isRunning })
    }
    // Also re-read when the tab is shown again: the profile may have been renamed on the other tab.
    LaunchedEffect(mainState.selectedGuid, currentTab) {
        viewModel.refreshSelectedServer(mainState.selectedGuid)
    }
    RotationWindowEffects(running = rotation.running, outcome = rotation.outcome, exitWhenDone = config.exitAppWhenDone)

    fun start(connectXray: Boolean) {
        if (!IpRotationManager.start(context, connectXray)) context.toast(R.string.home_rotation_running)
    }

    /** VPN consent requested before a run that connects Xray when the IP matches. */
    val vpnPermission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == Activity.RESULT_OK) start(connectXray = true)
        else context.toast(R.string.home_vpn_permission_needed)
    }

    fun requestStart(connectXray: Boolean) {
        if (connectXray) {
            if (mainState.selectedGuid.isNullOrEmpty()) {
                context.toast(R.string.home_outcome_no_server)
                return
            }
            val consent = if (SettingsManager.isVpnMode()) VpnService.prepare(context) else null
            if (consent != null) {
                vpnPermission.launch(consent)
                return
            }
        }
        start(connectXray)
    }

    val onAction: (IpRotationAction) -> Unit = { action ->
        when (action) {
            is IpRotationAction.Start -> requestStart(action.connectXray)
            IpRotationAction.Stop -> IpRotationManager.stop()
            IpRotationAction.RefreshStatus -> IpRotationManager.refreshStatus(context)
            is IpRotationAction.UpdateConfig -> IpRotationManager.updateConfig(action.config)
            IpRotationAction.OpenAssistantSettings -> IpRotationManager.openAssistantSettings(context)
            IpRotationAction.CheckRoot -> viewModel.checkRoot()
            IpRotationAction.DismissOutcome -> IpRotationManager.consumeOutcome()
            IpRotationAction.ToggleXray -> onMainAction(MainAction.ToggleService)
            IpRotationAction.TestDelay -> onMainAction(MainAction.TestCurrentServer)
        }
    }

    val tabStates = rememberSaveableStateHolder()
    Column(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                // The navigation bar below already covers this inset.
                .consumeWindowInsets(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom))
        ) {
            tabStates.SaveableStateProvider(currentTab.name) {
                when (currentTab) {
                    HostTab.V2rayNG -> v2rayNG()
                    HostTab.IpRotation -> Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        val contentModifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing)
                        if (showSettings) {
                            BackHandler { showSettings = false }
                            IpRotationSettings(
                                rotationState = rotation,
                                config = config,
                                onAction = onAction,
                                onOpenRanges = { context.startActivity(Intent(context, IpRangesActivity::class.java)) },
                                onBack = { showSettings = false },
                                modifier = contentModifier,
                            )
                        } else {
                            val traffic by viewModel.sessionTraffic.collectAsStateWithLifecycle()
                            val server by viewModel.selectedServer.collectAsStateWithLifecycle()
                            IpRotationTab(
                                rotation = rotation,
                                config = config,
                                isRunning = mainState.isRunning,
                                server = server,
                                delayMillis = (mainState.status as? MainStatus.ConnectionTest)
                                    ?.result?.delayMillis?.takeIf { it >= 0 },
                                traffic = traffic,
                                onAction = onAction,
                                onOpenSettings = { showSettings = true },
                                onOpenServers = { currentTab = HostTab.V2rayNG },
                                modifier = contentModifier,
                            )
                        }
                    }
                }
            }
        }
        NavigationBar {
            HostTab.entries.forEach { tab ->
                NavigationBarItem(
                    selected = currentTab == tab,
                    onClick = { currentTab = tab },
                    icon = { Icon(painterResource(tab.iconRes), contentDescription = null) },
                    label = { Text(stringResource(tab.labelRes)) }
                )
            }
        }
    }
}

/** Keeps the screen on during a run and closes the app after a match when configured. */
@Composable
private fun RotationWindowEffects(running: Boolean, outcome: IpRotationOutcome?, exitWhenDone: Boolean) {
    val view = LocalView.current
    val activity = LocalActivity.current
    DisposableEffect(view, running) {
        view.keepScreenOn = running
        onDispose { view.keepScreenOn = false }
    }
    LaunchedEffect(outcome) {
        if (outcome !is IpRotationOutcome.Matched) return@LaunchedEffect
        // Leave time for the match tone and the core start request before closing.
        if (exitWhenDone) delay(EXIT_AFTER_MATCH_MS)
        IpRotationManager.consumeOutcome()
        if (exitWhenDone) activity?.finishAndRemoveTask()
    }
}

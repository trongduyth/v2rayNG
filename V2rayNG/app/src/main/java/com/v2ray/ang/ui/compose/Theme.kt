package com.v2ray.ang.ui.compose

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.v2ray.ang.AppConfig
import com.v2ray.ang.handler.MmkvManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

// 4G VPN brand palette: blue accent on cool neutrals; green/amber status colors below.
private val LightColor = lightColorScheme(
    primary = Color(0xFF1D6FD8), // Blue
    onPrimary = Color(0xFFFFFFFF), // White
    primaryContainer = Color(0xFFDCEAFF), // Pale Blue
    onPrimaryContainer = Color(0xFF0B2A52), // Navy
    secondary = Color(0xFF1D6FD8), // Blue
    onSecondary = Color(0xFFFFFFFF), // White
    secondaryContainer = Color(0xFFDCEAFF), // Pale Blue
    onSecondaryContainer = Color(0xFF0B2A52), // Navy
    tertiary = Color(0xFF047857), // Green
    onTertiary = Color(0xFFFFFFFF), // White
    tertiaryContainer = Color(0xFFCDEFE1), // Light Green
    onTertiaryContainer = Color(0xFF00281A), // Dark Green
    error = Color(0xFFB91C1C), // Red
    errorContainer = Color(0xFFFDE2E2), // Light Red
    onError = Color(0xFFFFFFFF), // White
    onErrorContainer = Color(0xFF450A0A), // Dark Red
    background = Color(0xFFF6F8FA), // Cool White
    onBackground = Color(0xFF111820), // Near Black
    surface = Color(0xFFF6F8FA), // Cool White
    onSurface = Color(0xFF111820), // Near Black
    surfaceVariant = Color(0xFFE4EAF0), // Light Slate
    onSurfaceVariant = Color(0xFF4E5B67), // Slate
    outline = Color(0xFF8593A0), // Medium Slate
    outlineVariant = Color(0xFFD5DDE5), // Light Slate
    inverseSurface = Color(0xFF1E2731), // Dark Slate
    inverseOnSurface = Color(0xFFE9EEF3), // Very Light Slate
    inversePrimary = Color(0xFF7DB8FF), // Light Blue
    scrim = Color(0xFF000000), // Black
    surfaceTint = Color(0xFF1D6FD8), // Blue
    surfaceContainerLowest = Color(0xFFFFFFFF), // White
    surfaceContainerLow = Color(0xFFF0F3F6), // Very Light Slate
    surfaceContainer = Color(0xFFFFFFFF), // White (cards)
    surfaceContainerHigh = Color(0xFFEEF2F6), // Light Slate
    surfaceContainerHighest = Color(0xFFE4EAF0), // Light Slate
)

private val DarkColor = darkColorScheme(
    primary = Color(0xFF4F9DFF), // Blue
    onPrimary = Color(0xFF0B1A2E), // Navy
    primaryContainer = Color(0xFF13233A), // Deep Blue
    onPrimaryContainer = Color(0xFFCFE3FF), // Pale Blue
    secondary = Color(0xFF4F9DFF), // Blue
    onSecondary = Color(0xFF0B1A2E), // Navy
    secondaryContainer = Color(0xFF13233A), // Deep Blue
    onSecondaryContainer = Color(0xFFCFE3FF), // Pale Blue
    tertiary = Color(0xFF34D399), // Mint Green
    onTertiary = Color(0xFF06261A), // Dark Green
    tertiaryContainer = Color(0xFF0F2A22), // Deep Green
    onTertiaryContainer = Color(0xFFA7E9CF), // Light Green
    error = Color(0xFFF7A8A8), // Light Red
    errorContainer = Color(0xFF2A1618), // Deep Red
    onError = Color(0xFF450A0A), // Dark Red
    onErrorContainer = Color(0xFFFDE2E2), // Pale Red
    background = Color(0xFF0E1318), // Near Black
    onBackground = Color(0xFFE9EEF3), // Light Slate
    surface = Color(0xFF0E1318), // Near Black
    onSurface = Color(0xFFE9EEF3), // Light Slate
    surfaceVariant = Color(0xFF1E2731), // Dark Slate
    onSurfaceVariant = Color(0xFF9AA8B5), // Slate
    outline = Color(0xFF56636F), // Medium Slate
    outlineVariant = Color(0xFF26313C), // Dark Slate
    inverseSurface = Color(0xFFE9EEF3), // Light Slate
    inverseOnSurface = Color(0xFF0E1318), // Near Black
    inversePrimary = Color(0xFF1D6FD8), // Blue
    scrim = Color(0xFF000000), // Black
    surfaceTint = Color(0xFF4F9DFF), // Blue
    surfaceContainerLowest = Color(0xFF0A0E12), // Black Slate
    surfaceContainerLow = Color(0xFF121820), // Dark Slate
    surfaceContainer = Color(0xFF161D24), // Dark Slate (cards)
    surfaceContainerHigh = Color(0xFF1E2731), // Dark Slate
    surfaceContainerHighest = Color(0xFF26313C), // Slate
)

// Semantic Colors
val colorPing = Color(0xFF009966) // Green
val colorPingRed = Color(0xFFFF0099) // Pink Red
val colorConfigType = Color(0xFFf97910) // Orange
val colorFabActive = Color(0xFFf97910) // Orange
val colorFabInactiveLight = Color(0xFF9C9C9C) // Gray
val colorFabInactiveDark = Color(0xFF646464) // Dark Gray
val dividerColorLight = Color(0xFFE0E0E0) // Light Gray
val dividerColorDark = Color(0xFF424242) // Dark Gray

// 4G VPN status colors: matched/connected, scanning/out of range, stop/error
@Composable
@ReadOnlyComposable
fun statusOkColor(): Color = if (LocalDarkTheme.current) Color(0xFF34D399) else Color(0xFF047857)

@Composable
@ReadOnlyComposable
fun statusWarnColor(): Color = if (LocalDarkTheme.current) Color(0xFFFBBF24) else Color(0xFFB45309)

@Composable
@ReadOnlyComposable
fun statusErrorColor(): Color = if (LocalDarkTheme.current) Color(0xFFF7A8A8) else Color(0xFFB91C1C)

// Toast Colors 85%
val toastNormalBgLight = Color(0xD9353A3E) // Dark Gray
val toastNormalBgDark = Color(0xD94A4F54) // Darker Gray
val toastSuccessBg = Color(0xD9388E3C) // Green
val toastErrorBg = Color(0xD9D50000) // Red
val toastInfoBg = Color(0xD93F51B5) // Indigo Blue
val toastIconCircleBg = Color(0x33FFFFFF) // Semi-transparent White
val toastTextColor = Color.White // White

object ThemeManager {
    private val _themeMode = MutableStateFlow(
        MmkvManager.decodeSettingsString(AppConfig.PREF_UI_MODE_NIGHT, "0") ?: "0"
    )
    val themeMode: StateFlow<String> = _themeMode.asStateFlow()

    private val _dynamicColorEnabled = MutableStateFlow(
        MmkvManager.decodeSettingsBool(AppConfig.PREF_DYNAMIC_COLOR, false)
    )
    val dynamicColorEnabled: StateFlow<Boolean> = _dynamicColorEnabled.asStateFlow()

    fun setThemeMode(mode: String) {
        MmkvManager.encodeSettings(AppConfig.PREF_UI_MODE_NIGHT, mode)
        _themeMode.value = mode
    }

    fun setDynamicColorEnabled(enabled: Boolean) {
        MmkvManager.encodeSettings(AppConfig.PREF_DYNAMIC_COLOR, enabled)
        _dynamicColorEnabled.value = enabled
    }

    fun refresh() {
        _themeMode.value =
            MmkvManager.decodeSettingsString(AppConfig.PREF_UI_MODE_NIGHT, "0") ?: "0"
        _dynamicColorEnabled.value =
            MmkvManager.decodeSettingsBool(AppConfig.PREF_DYNAMIC_COLOR, false)
    }
}

@Composable
fun resolveDarkTheme(): Boolean {
    val mode by ThemeManager.themeMode.collectAsState()
    return when (mode) {
        "1" -> false
        "2" -> true
        else -> isSystemInDarkTheme()
    }
}

val LocalDarkTheme = compositionLocalOf { false }

@Composable
fun AppTheme(
    darkTheme: Boolean = resolveDarkTheme(),
    content: @Composable () -> Unit
) {
    val dynamicColor by ThemeManager.dynamicColorEnabled.collectAsState()
    val context = LocalContext.current
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }

        darkTheme -> DarkColor
        else -> LightColor
    }
    val snackbarController = rememberAppSnackbarController()

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val activity = view.context as? Activity ?: return@SideEffect
            val window = activity.window
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !darkTheme
                isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    CompositionLocalProvider(
        LocalDarkTheme provides darkTheme,
        LocalAppSnackbar provides snackbarController
    ) {
        MaterialTheme(
            colorScheme = colorScheme
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                AppSnackbarBridge(controller = snackbarController)
                content()
                AppSnackbarHost(hostState = snackbarController.hostState)
            }
        }
    }
}

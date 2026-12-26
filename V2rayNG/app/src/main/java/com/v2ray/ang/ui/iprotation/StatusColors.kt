package com.v2ray.ang.ui.iprotation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import com.v2ray.ang.ui.mobile.compose.LocalDarkTheme

// IP rotation status colors: matched/connected, scanning/out of range, stop/error

@Composable
@ReadOnlyComposable
internal fun statusOkColor(): Color = if (LocalDarkTheme.current) Color(0xFF34D399) else Color(0xFF047857)

@Composable
@ReadOnlyComposable
internal fun statusWarnColor(): Color = if (LocalDarkTheme.current) Color(0xFFFBBF24) else Color(0xFFB45309)

@Composable
@ReadOnlyComposable
internal fun statusErrorColor(): Color = if (LocalDarkTheme.current) Color(0xFFF7A8A8) else Color(0xFFB91C1C)

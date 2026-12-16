// Copyright (C) 2026 Omega Z Contributors
// SPDX-License-Identifier: GPL-3.0-or-later

package com.omegaz.linux.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import com.omegaz.linux.OmegaViewModel
import com.omegaz.linux.container.DisplayBridge
import com.omegaz.linux.container.SessionUiEvent
import com.omegaz.linux.container.ThemeMode
import com.omegaz.linux.ui.theme.OmegaTheme
import com.omegaz.linux.ui.theme.toMaterialYouPalette

private enum class OmegaTab(val label: String) {
    HOME("Omega Z"),
    APPS("Apps"),
    SETTINGS("Settings"),
}

/** Root Compose shell applying Material You theming, navigation, and AVNC/X11/Terminal launch routing. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OmegaApp(viewModel: OmegaViewModel) {
    val state by viewModel.uiState.collectAsState()
    val sessions by viewModel.sessions.collectAsState()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    var currentTab by remember { mutableStateOf(OmegaTab.HOME) }
    var openTerminalId by remember { mutableStateOf<String?>(null) }

    OmegaTheme(
        themeMode = state.settings.themeMode,
        dynamicColor = state.settings.dynamicColor,
    ) {
        val systemDark = isSystemInDarkTheme()
        val isDark = when (state.settings.themeMode) {
            ThemeMode.SYSTEM -> systemDark
            ThemeMode.DARK -> true
            ThemeMode.LIGHT -> false
        }
        val activeColors = MaterialTheme.colorScheme
        LaunchedEffect(activeColors, isDark) {
            viewModel.updatePalette(activeColors.toMaterialYouPalette(isDark))
        }

        LaunchedEffect(Unit) {
            viewModel.events.collect { event ->
                when (event) {
                    is SessionUiEvent.OpenTerminal -> openTerminalId = event.sessionId
                    is SessionUiEvent.OpenAvnc -> {
                        DisplayBridge.openAvnc(
                            context = context,
                            unixSocketPath = event.socketPath,
                            adaptToScreen = true,
                        )
                    }
                    is SessionUiEvent.OpenTermuxX11 -> DisplayBridge.openTermuxX11(context)
                    is SessionUiEvent.ShowError -> snackbarHostState.showSnackbar(event.message)
                }
            }
        }

        val activeTerminalSession = openTerminalId?.let { id ->
            sessions.firstOrNull { it.spec.id == id && it.terminal != null }
        }
        if (activeTerminalSession != null) {
            TerminalScreen(
                session = activeTerminalSession,
                onBack = { openTerminalId = null },
                onStop = {
                    viewModel.stopSession(activeTerminalSession.spec.id)
                    openTerminalId = null
                },
                setScreenListener = viewModel::setScreenListener,
            )
        } else {
            val activeCount = sessions.count { it.running }
            Scaffold(
                snackbarHost = { SnackbarHost(snackbarHostState) },
                topBar = {
                    TopAppBar(
                        title = {
                            Text(
                                currentTab.label,
                                fontWeight = FontWeight.Bold,
                            )
                        },
                    )
                },
                bottomBar = {
                    NavigationBar {
                        NavigationBarItem(
                            selected = currentTab == OmegaTab.HOME,
                            onClick = { currentTab = OmegaTab.HOME },
                            icon = {
                                BadgedBox(
                                    badge = {
                                        if (activeCount > 0) Badge { Text("$activeCount") }
                                    },
                                ) {
                                    Icon(Icons.Rounded.Home, "Home")
                                }
                            },
                            label = { Text("Home") },
                        )
                        NavigationBarItem(
                            selected = currentTab == OmegaTab.APPS,
                            onClick = { currentTab = OmegaTab.APPS },
                            icon = { Icon(OmegaIcons.Apps, "Apps") },
                            label = { Text("Apps") },
                        )
                        NavigationBarItem(
                            selected = currentTab == OmegaTab.SETTINGS,
                            onClick = { currentTab = OmegaTab.SETTINGS },
                            icon = { Icon(Icons.Rounded.Settings, "Settings") },
                            label = { Text("Settings") },
                        )
                    }
                },
            ) { innerPadding ->
                when (currentTab) {
                    OmegaTab.HOME -> HomeScreen(
                        state = state,
                        sessions = sessions,
                        onInstallArch = viewModel::installBaseArch,
                        onInstallHyprland = viewModel::installHyprlandDesktop,
                        onLaunchHyprland = viewModel::launchHyprlandDesktop,
                        onLaunchVirglX11 = { viewModel.launchVirglX11Session() },
                        onLaunchTerminal = { viewModel.launchTerminal() },
                        onSyncTheme = viewModel::syncMaterialYouNow,
                        onDismissInstall = viewModel::dismissInstallBanner,
                        onReopenSession = viewModel::reopenSession,
                        onStopSession = viewModel::stopSession,
                        onDismissSession = viewModel::dismissSession,
                        contentPadding = innerPadding,
                    )
                    OmegaTab.APPS -> AppsScreen(
                        state = state,
                        onRefreshApps = viewModel::refreshContainerState,
                        onLaunchDesktopApp = viewModel::launchDesktopApp,
                        onRunVirglCommand = { title, cmd ->
                            viewModel.launchVirglX11Session(command = cmd, title = title)
                        },
                        onRunTerminalCommand = { title, cmd ->
                            viewModel.launchTerminal(command = cmd, title = title)
                        },
                        contentPadding = innerPadding,
                    )
                    OmegaTab.SETTINGS -> SettingsScreen(
                        state = state,
                        onUpdateSettings = viewModel::updateSettings,
                        onWipeContainer = viewModel::wipeContainer,
                        contentPadding = innerPadding,
                    )
                }
            }
        }
    }
}

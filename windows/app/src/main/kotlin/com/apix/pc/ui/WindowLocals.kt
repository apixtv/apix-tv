package com.apix.pc.ui

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.window.WindowState

/** The main window, so the player can go fullscreen / mini-player like Android's PiP. */
val LocalAppWindow = staticCompositionLocalOf<ComposeWindow?> { null }
val LocalAppWindowState = staticCompositionLocalOf<WindowState?> { null }

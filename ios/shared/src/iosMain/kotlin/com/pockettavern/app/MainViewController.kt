package com.pockettavern.app

import androidx.compose.ui.uikit.OnFocusBehavior
import androidx.compose.ui.window.ComposeUIViewController
import com.pockettavern.app.ui.App
import platform.UIKit.UIViewController

private val container by lazy { AppContainer(IosPlatform()) }

/** Called from Swift (ContentView.swift). */
fun MainViewController(): UIViewController = ComposeUIViewController(
    configure = { onFocusBehavior = OnFocusBehavior.DoNothing },  // the screens move themselves above the keyboard
) { App(container) }

// Copyright (C) 2026 Omega Z Contributors
// SPDX-License-Identifier: GPL-3.0-or-later

package com.omegaz.linux.ui

import android.view.KeyEvent
import android.view.MotionEvent
import android.view.inputmethod.InputMethodManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.omegaz.linux.container.RunningSession
import com.termux.terminal.TerminalSession
import com.termux.view.TerminalView
import com.termux.view.TerminalViewClient

private val TerminalBackground = Color(0xFF0E1015)

/** Full-screen interactive Arch Linux ARM terminal backed by Termux TerminalView. */
@Composable
fun TerminalScreen(
    session: RunningSession,
    onBack: () -> Unit,
    onStop: () -> Unit,
    setScreenListener: (String, (() -> Unit)?) -> Unit,
) {
    val terminal = session.terminal ?: return
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val density = LocalDensity.current
    var textPx by remember { mutableIntStateOf(with(density) { 13.dp.roundToPx() }) }
    val modifiers = remember { TerminalModifiers() }
    var terminalView by remember { mutableStateOf<TerminalView?>(null) }

    DisposableEffect(session.spec.id, terminalView) {
        val v = terminalView
        setScreenListener(session.spec.id) { v?.onScreenUpdated() }
        onDispose { setScreenListener(session.spec.id, null) }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(TerminalBackground)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 2.dp),
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = Color.White)
            }
            Column(Modifier.weight(1f)) {
                Text(
                    session.spec.title,
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    session.title ?: session.statusText,
                    color = Color.White.copy(alpha = 0.65f),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                )
            }
            TextButton(
                onClick = {
                    terminalView?.let { tv ->
                        tv.requestFocus()
                        context.getSystemService(InputMethodManager::class.java)
                            ?.showSoftInput(tv, InputMethodManager.SHOW_IMPLICIT)
                    }
                },
            ) {
                Text("Keyboard", color = MaterialTheme.colorScheme.primary)
            }
            if (session.running) {
                FilledTonalButton(
                    onClick = onStop,
                    modifier = Modifier.padding(end = 8.dp),
                ) {
                    Icon(Icons.Rounded.Close, null)
                    Spacer(Modifier.width(4.dp))
                    Text("Stop")
                }
            }
        }

        AndroidView(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            factory = { ctx ->
                TerminalView(ctx, null).apply {
                    setBackgroundColor(android.graphics.Color.TRANSPARENT)
                    setTextSize(textPx)
                    isFocusable = true
                    isFocusableInTouchMode = true
                    setTerminalViewClient(
                        OmegaTerminalClient(this, modifiers) { scale ->
                            val minPx = with(density) { 8.dp.roundToPx() }
                            val maxPx = with(density) { 30.dp.roundToPx() }
                            val next = (textPx * scale).toInt().coerceIn(minPx, maxPx)
                            if (next != textPx) {
                                textPx = next
                                setTextSize(next)
                            }
                        },
                    )
                    attachSession(terminal)
                    terminalView = this
                    post {
                        requestFocus()
                        ctx.getSystemService(InputMethodManager::class.java)
                            ?.showSoftInput(this, InputMethodManager.SHOW_IMPLICIT)
                    }
                }
            },
            update = { view ->
                if (view.currentSession !== terminal) {
                    view.attachSession(terminal)
                }
            },
        )

        ExtraKeysRow(modifiers) { code ->
            terminalView?.let { sendKey(it, code) }
        }
    }
}

private class TerminalModifiers {
    var ctrl by mutableStateOf(false)
    var alt by mutableStateOf(false)
}

@Composable
private fun ExtraKeysRow(modifiers: TerminalModifiers, onKey: (Int) -> Unit) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 8.dp, vertical = 6.dp),
    ) {
        ExtraKeyPill("CTRL", toggled = modifiers.ctrl) { modifiers.ctrl = !modifiers.ctrl }
        ExtraKeyPill("ALT", toggled = modifiers.alt) { modifiers.alt = !modifiers.alt }
        EXTRA_KEYS.forEach { (label, code) ->
            ExtraKeyPill(label) { onKey(code) }
        }
    }
}

@Composable
private fun ExtraKeyPill(label: String, toggled: Boolean = false, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val bg by animateColorAsState(
        targetValue = if (toggled) c.primary else Color.White.copy(alpha = 0.09f),
        animationSpec = tween(140),
        label = "extra_key",
    )
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = bg,
        contentColor = if (toggled) c.onPrimary else Color.White,
    ) {
        Text(
            label,
            fontFamily = FontFamily.Monospace,
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier
                .widthIn(min = 44.dp)
                .height(36.dp)
                .padding(horizontal = 12.dp, vertical = 8.dp),
        )
    }
}

private fun sendKey(view: TerminalView, keyCode: Int) {
    view.onKeyDown(keyCode, KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
    view.onKeyUp(keyCode, KeyEvent(KeyEvent.ACTION_UP, keyCode))
}

private val EXTRA_KEYS = listOf(
    "ESC" to KeyEvent.KEYCODE_ESCAPE,
    "TAB" to KeyEvent.KEYCODE_TAB,
    "/" to KeyEvent.KEYCODE_SLASH,
    "-" to KeyEvent.KEYCODE_MINUS,
    "←" to KeyEvent.KEYCODE_DPAD_LEFT,
    "↓" to KeyEvent.KEYCODE_DPAD_DOWN,
    "↑" to KeyEvent.KEYCODE_DPAD_UP,
    "→" to KeyEvent.KEYCODE_DPAD_RIGHT,
    "HOME" to KeyEvent.KEYCODE_MOVE_HOME,
    "END" to KeyEvent.KEYCODE_MOVE_END,
)

private class OmegaTerminalClient(
    private val view: TerminalView,
    private val modifiers: TerminalModifiers,
    private val onZoom: (Float) -> Unit,
) : TerminalViewClient {
    override fun onScale(scale: Float): Float {
        if (scale < 0.9f || scale > 1.1f) {
            onZoom(scale)
            return 1f
        }
        return scale
    }

    override fun onSingleTapUp(e: MotionEvent?) {
        view.requestFocus()
        view.context.getSystemService(InputMethodManager::class.java)
            ?.showSoftInput(view, InputMethodManager.SHOW_IMPLICIT)
    }

    override fun shouldBackButtonBeMappedToEscape() = false
    override fun shouldEnforceCharBasedInput() = true
    override fun shouldUseCtrlSpaceWorkaround() = false
    override fun isTerminalViewSelected() = true
    override fun copyModeChanged(copyMode: Boolean) {}
    override fun onKeyDown(keyCode: Int, e: KeyEvent?, session: TerminalSession?) = false
    override fun onKeyUp(keyCode: Int, e: KeyEvent?) = false
    override fun onLongPress(event: MotionEvent?) = false

    override fun readControlKey() = modifiers.ctrl.also { if (it) modifiers.ctrl = false }
    override fun readAltKey() = modifiers.alt.also { if (it) modifiers.alt = false }
    override fun readShiftKey() = false
    override fun readFnKey() = false

    override fun onCodePoint(codePoint: Int, ctrlDown: Boolean, session: TerminalSession?) = false
    override fun onEmulatorSet() {}

    override fun logError(tag: String?, message: String?) {}
    override fun logWarn(tag: String?, message: String?) {}
    override fun logInfo(tag: String?, message: String?) {}
    override fun logDebug(tag: String?, message: String?) {}
    override fun logVerbose(tag: String?, message: String?) {}
    override fun logStackTraceWithMessage(tag: String?, message: String?, e: Exception?) {}
    override fun logStackTrace(tag: String?, e: Exception?) {}
}

package com.wiperspace.maas.ui.terminal

import android.content.Context
import android.util.TypedValue
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.termux.terminal.KeyHandler
import com.termux.terminal.TerminalColorScheme
import com.termux.terminal.TerminalColors
import com.termux.terminal.TerminalEmulator
import com.termux.terminal.TerminalSession
import com.termux.terminal.TerminalSessionClient
import com.termux.view.TerminalView
import com.termux.view.TerminalViewClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File

/**
 * A real embedded terminal that uses the Termux PTY terminal emulator.
 * This provides full ANSI escape sequence support, proper PTY subprocess
 * handling, and a proper terminal experience.
 */
@Composable
fun RealTerminalView(
    modifier: Modifier = Modifier,
    isVisible: Boolean = true,
    existingSession: TerminalSession? = null,
    shellPath: String = "/system/bin/sh",
    shellArgs: Array<String>? = null,
    workingDirectory: String = "/data/data/com.termux/files/home",
    environmentVars: Array<String> = emptyArray(),
    textSizeSp: Int = 14,
    theme: TerminalTheme = TerminalTheme.CYBER_DARK,
    ctrlActive: Boolean = false,
    altActive: Boolean = false,
    onConsumeModifier: (() -> Unit)? = null,
    onFontSizeChange: ((Int) -> Unit)? = null,
    onTerminalReady: ((TerminalSession) -> Unit)? = null,
    onPortDetected: ((Int) -> Unit)? = null
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentCtrlActive by rememberUpdatedState(ctrlActive)
    val currentAltActive by rememberUpdatedState(altActive)
    val currentOnConsumeModifier by rememberUpdatedState(onConsumeModifier)

    var terminalSession by remember { mutableStateOf<TerminalSession?>(existingSession) }
    var lastAppliedTextSizeSp by remember { mutableStateOf(-1) }
    var lastAppliedTheme by remember { mutableStateOf<TerminalTheme?>(null) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> {
                    // Terminal continues running in background
                }
                Lifecycle.Event.ON_RESUME -> {
                    // Resume terminal
                }
                Lifecycle.Event.ON_DESTROY -> {
                    // Keep TerminalSession PTY alive in MaaSRuntimeHolder across Activity close/recreate.
                }
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            // Do NOT kill session on tab switch/recomposition - preserve background workloads
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF000000))
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                val view = TerminalView(ctx, null)
                var lastTranscriptScanMs = 0L

                val terminalClient = object : TerminalSessionClient {
                    override fun onTextChanged(changedSession: TerminalSession) {
                        view.onScreenUpdated()
                        val now = System.currentTimeMillis()
                        if (onPortDetected != null && now - lastTranscriptScanMs > 1500L) {
                            lastTranscriptScanMs = now
                            try {
                                val transcript = changedSession.emulator?.screen?.transcriptText
                                if (!transcript.isNullOrBlank()) {
                                    detectPortFromTranscript(transcript, onPortDetected)
                                }
                            } catch (_: Exception) {}
                        }
                    }

                    override fun onTitleChanged(changedSession: TerminalSession) {
                        // Title changed
                    }

                    override fun onSessionFinished(finishedSession: TerminalSession) {
                        val exitCode = finishedSession.exitStatus
                        if (exitCode != 0 && shellPath != "/system/bin/sh") {
                            view.post {
                                try {
                                    val fallbackHome = File(ctx.filesDir, "home").apply { mkdirs() }.absolutePath
                                    val fallbackSession = TerminalSession(
                                        "/system/bin/sh",
                                        fallbackHome,
                                        arrayOf("sh", "-i"),
                                        arrayOf(
                                            "PREFIX=${ctx.filesDir.absolutePath}/usr",
                                            "HOME=$fallbackHome",
                                            "PATH=${ctx.filesDir.absolutePath}/usr/bin:/system/bin:/system/xbin",
                                            "TERM=xterm-256color",
                                            "SHELL=/system/bin/sh",
                                            "PS1=\\u@maas:\\w\\$ "
                                        ),
                                        2000,
                                        this
                                    )
                                    terminalSession = fallbackSession
                                    view.attachSession(fallbackSession)
                                    onTerminalReady?.invoke(fallbackSession)
                                    view.postDelayed({
                                        fallbackSession.write("\n")
                                    }, 200)
                                } catch (_: Exception) {}
                            }
                        } else {
                            view.onScreenUpdated()
                        }
                    }

                    override fun onCopyTextToClipboard(session: TerminalSession, text: String) {
                        // Copy to clipboard handled by TerminalView
                    }

                    override fun onPasteTextFromClipboard(session: TerminalSession?) {
                        // Paste from clipboard handled by TerminalView
                    }

                    override fun onBell(session: TerminalSession) {
                        // Bell sound
                    }

                    override fun onColorsChanged(session: TerminalSession) {
                        view.onScreenUpdated()
                    }

                    override fun onTerminalCursorStateChange(state: Boolean) {
                        view.onScreenUpdated()
                    }

                    override fun setTerminalShellPid(session: TerminalSession, pid: Int) {
                        // PID tracked
                    }

                    override fun getTerminalCursorStyle(): Int? = TerminalEmulator.TERMINAL_CURSOR_STYLE_BLOCK

                    override fun logError(tag: String, message: String) {}
                    override fun logWarn(tag: String, message: String) {}
                    override fun logInfo(tag: String, message: String) {}
                    override fun logDebug(tag: String, message: String) {}
                    override fun logVerbose(tag: String, message: String) {}
                    override fun logStackTraceWithMessage(tag: String, message: String, e: Exception) {}
                    override fun logStackTrace(tag: String, e: Exception) {}
                }

                val viewClient = object : TerminalViewClient {
                    override fun onSingleTapUp(event: android.view.MotionEvent) {
                        view.requestFocus()
                        view.requestFocusFromTouch()
                        val imm = ctx.getSystemService(Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager
                        imm?.showSoftInput(view, android.view.inputmethod.InputMethodManager.SHOW_FORCED)
                    }

                    override fun onLongPress(event: android.view.MotionEvent): Boolean = false

                    override fun onKeyDown(
                        keyCode: Int,
                        event: android.view.KeyEvent,
                        session: TerminalSession
                    ): Boolean {
                        val isCtrl = currentCtrlActive || event.isCtrlPressed
                        if (isCtrl && (keyCode == android.view.KeyEvent.KEYCODE_C || event.unicodeChar == 'c'.code || event.unicodeChar == 'C'.code)) {
                            return sendCtrlSignal(session, "\u0003", currentOnConsumeModifier)
                        }
                        if (isCtrl && (keyCode == android.view.KeyEvent.KEYCODE_D || event.unicodeChar == 'd'.code || event.unicodeChar == 'D'.code)) {
                            return sendCtrlSignal(session, "\u0004", currentOnConsumeModifier)
                        }
                        if (isCtrl && (keyCode == android.view.KeyEvent.KEYCODE_Z || event.unicodeChar == 'z'.code || event.unicodeChar == 'Z'.code)) {
                            return sendCtrlSignal(session, "\u001a", currentOnConsumeModifier)
                        }
                        if (isCtrl && (keyCode == android.view.KeyEvent.KEYCODE_V || event.unicodeChar == 'v'.code || event.unicodeChar == 'V'.code)) {
                            return pasteFromClipboard(ctx, view, session, currentOnConsumeModifier)
                        }
                        return false
                    }

                    override fun onKeyUp(
                        keyCode: Int,
                        event: android.view.KeyEvent
                    ): Boolean = false

                    override fun readShiftKey(): Boolean = false

                    override fun readControlKey(): Boolean = currentCtrlActive

                    override fun readAltKey(): Boolean = currentAltActive

                    override fun readFnKey(): Boolean = false

                    override fun onCodePoint(
                        codePoint: Int,
                        controlDown: Boolean,
                        session: TerminalSession
                    ): Boolean {
                        val isCtrl = controlDown || currentCtrlActive
                        if (isCtrl && (codePoint == 'c'.code || codePoint == 'C'.code || codePoint == 3)) {
                            return sendCtrlSignal(session, "\u0003", currentOnConsumeModifier)
                        }
                        if (isCtrl && (codePoint == 'd'.code || codePoint == 'D'.code || codePoint == 4)) {
                            return sendCtrlSignal(session, "\u0004", currentOnConsumeModifier)
                        }
                        if (isCtrl && (codePoint == 'z'.code || codePoint == 'Z'.code || codePoint == 26)) {
                            return sendCtrlSignal(session, "\u001a", currentOnConsumeModifier)
                        }
                        if (isCtrl && (codePoint == 'v'.code || codePoint == 'V'.code || codePoint == 22)) {
                            return pasteFromClipboard(ctx, view, session, currentOnConsumeModifier)
                        }
                        if (currentCtrlActive || currentAltActive) {
                            currentOnConsumeModifier?.invoke()
                        }
                        return false
                    }

                    override fun shouldBackButtonBeMappedToEscape(): Boolean = false
                    override fun shouldUseCtrlSpaceWorkaround(): Boolean = false
                    override fun shouldEnforceCharBasedInput(): Boolean = false
                    override fun isTerminalViewSelected(): Boolean = true

                    override fun onScale(scale: Float): Float {
                        if (scale < 0.9f || scale > 1.1f) {
                            val newSize = if (scale > 1f) (textSizeSp + 1).coerceAtMost(36) else (textSizeSp - 1).coerceAtLeast(8)
                            if (newSize != textSizeSp) {
                                onFontSizeChange?.invoke(newSize)
                            }
                            return 1.0f
                        }
                        return scale
                    }

                    override fun copyModeChanged(copyMode: Boolean) {}

                    override fun onEmulatorSet() {
                        view.onScreenUpdated()
                        view.post { view.invalidate() }
                    }

                    override fun logError(tag: String, message: String) {}
                    override fun logWarn(tag: String, message: String) {}
                    override fun logInfo(tag: String, message: String) {}
                    override fun logDebug(tag: String, message: String) {}
                    override fun logVerbose(tag: String, message: String) {}
                    override fun logStackTraceWithMessage(tag: String, message: String, e: Exception) {}
                    override fun logStackTrace(tag: String, e: Exception) {}
                }

                view.setTerminalViewClient(viewClient)
                view.isFocusable = true
                view.isFocusableInTouchMode = true

                // Build the shell environment
                val prefix = "${context.filesDir.absolutePath}/usr"
                val homeDir = File(context.filesDir, "home").apply { mkdirs() }.absolutePath
                val tmpDir = File(context.filesDir, "tmp").apply { mkdirs() }.absolutePath
                val binDir = "$prefix/bin"
                val libDir = "$prefix/lib"

                // Run heavy filesystem / proxy startup off the main UI thread
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val etcDir = File(context.filesDir, "usr/etc").apply { mkdirs() }
                        val resolvConf = File(etcDir, "resolv.conf")
                        if (!resolvConf.exists() || resolvConf.length() == 0L) {
                            resolvConf.writeText("nameserver 1.1.1.1\nnameserver 8.8.8.8\n")
                        }

                        val aptLib = File(context.filesDir, "usr/lib/apt")
                        if (aptLib.exists()) {
                            aptLib.walkTopDown().forEach { f ->
                                if (f.isFile && !f.canExecute()) {
                                    f.setReadable(true, false)
                                    f.setExecutable(true, false)
                                    try { android.system.Os.chmod(f.absolutePath, 493) } catch (_: Exception) {}
                                }
                            }
                        }
                    } catch (_: Exception) {}
                    com.wiperspace.maas.engine.LocalConnectProxy.start()
                }
                val resolvConf = File(context.filesDir, "usr/etc/resolv.conf")

                val shellEnv = if (environmentVars.isEmpty()) {
                    if (shellArgs != null) {
                        // Clean, isolated environment for Ubuntu / PRoot containers
                        arrayOf(
                            "TERM=xterm-256color",
                            "COLORTERM=truecolor",
                            "LANG=C.UTF-8",
                            "HOME=$homeDir",
                            "PATH=/system/bin:/system/xbin"
                        )
                    } else {
                        val envList = mutableListOf(
                            "PREFIX=$prefix",
                            "HOME=$homeDir",
                            "TMPDIR=$tmpDir",
                            "PATH=$binDir:/system/bin:/system/xbin",
                            "LD_LIBRARY_PATH=$libDir:/system/lib64:/system/lib",
                            "TERM=xterm-256color",
                            "COLORTERM=truecolor",
                            "LANG=en_US.UTF-8",
                            "SHELL=$shellPath",
                            "PS1=\\u@maas:\\w\\$ ",
                            "RESOLV_CONF=${resolvConf.absolutePath}",
                            "APT_CONFIG=$prefix/etc/apt/apt.conf",
                            "DPKG_ADMINDIR=$prefix/var/lib/dpkg",
                            "SSL_CERT_FILE=$prefix/etc/tls/cert.pem",
                            "CURL_CA_BUNDLE=$prefix/etc/tls/cert.pem",
                            "SSL_CERT_DIR=/system/etc/security/cacerts"
                        )
                        val termuxExec = File(libDir, "libtermux-exec.so")
                        if (termuxExec.exists() && termuxExec.canRead()) {
                            envList.add("LD_PRELOAD=${termuxExec.absolutePath}")
                        }
                        envList.toTypedArray()
                    }
                } else {
                    environmentVars
                }

                val sessionToAttach = if (existingSession != null && existingSession.isRunning) {
                    existingSession.updateTerminalSessionClient(terminalClient)
                    existingSession
                } else {
                    val shellName = File(shellPath).name
                    val finalShellArgs = shellArgs ?: arrayOf(shellName, "-i")

                    TerminalSession(
                        shellPath,
                        workingDirectory,
                        finalShellArgs,
                        shellEnv,
                        2000,
                        terminalClient
                    )
                }

                terminalSession = sessionToAttach
                view.attachSession(sessionToAttach)
                val density = ctx.resources.displayMetrics.scaledDensity
                val pxSize = (textSizeSp * density).toInt().coerceIn(16, 120)
                view.setTextSize(pxSize)
                view.setPadding(16, 16, 16, 16)

                theme.applyTheme()
                try {
                    view.mEmulator?.mColors?.reset()
                    view.onScreenUpdated()
                    view.post { view.invalidate() }
                } catch (_: Exception) {}

                onTerminalReady?.invoke(sessionToAttach)

                view.tag = terminalClient
                view
            },
            update = { view ->
                val targetVisibility = if (isVisible) android.view.View.VISIBLE else android.view.View.INVISIBLE
                if (view.visibility != targetVisibility) {
                    view.visibility = targetVisibility
                }
                if (existingSession != null && existingSession.isRunning && view.currentSession != existingSession) {
                    (view.tag as? TerminalSessionClient)?.let { existingSession.updateTerminalSessionClient(it) }
                    view.attachSession(existingSession)
                    terminalSession = existingSession
                    onTerminalReady?.invoke(existingSession)
                    try {
                        view.mEmulator?.mColors?.reset()
                        view.onScreenUpdated()
                        view.post { view.invalidate() }
                    } catch (_: Exception) {}
                }
                val sizeChanged = lastAppliedTextSizeSp != textSizeSp
                val themeChanged = lastAppliedTheme != theme
                if (sizeChanged) {
                    val density = view.context.resources.displayMetrics.scaledDensity
                    val pxSize = (textSizeSp * density).toInt().coerceIn(16, 120)
                    view.setTextSize(pxSize)
                    lastAppliedTextSizeSp = textSizeSp
                }
                if (themeChanged) {
                    theme.applyTheme()
                    lastAppliedTheme = theme
                }
                if (sizeChanged || themeChanged) {
                    try {
                        view.mEmulator?.mColors?.reset()
                        view.onScreenUpdated()
                    } catch (_: Exception) {}
                }
            }
        )
    }
}

private fun sendCtrlSignal(
    session: TerminalSession,
    sequence: String,
    onConsumeModifier: (() -> Unit)?
): Boolean {
    session.write(sequence)
    onConsumeModifier?.invoke()
    return true
}

private fun pasteFromClipboard(
    ctx: Context,
    view: TerminalView,
    session: TerminalSession,
    onConsumeModifier: (() -> Unit)?
): Boolean {
    val clipboard = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
    val clipText = clipboard?.primaryClip
        ?.takeIf { it.itemCount > 0 }
        ?.getItemAt(0)
        ?.coerceToText(ctx)
        ?.toString()
    if (!clipText.isNullOrEmpty()) {
        val emulator = view.mEmulator
        if (emulator != null) {
            emulator.paste(clipText)
        } else {
            session.write(clipText)
        }
    }
    onConsumeModifier?.invoke()
    return true
}

private val portRegexes = listOf(
    Regex("""(?:https?://)?(?:localhost|127\.0\.0\.1|0\.0\.0\.0):([0-9]{2,5})""", RegexOption.IGNORE_CASE),
    Regex("""(?:listening|running|serving|started|bound)\s+(?:on|at)?\s*(?:https?://)?(?:localhost|127\.0\.0\.1|0\.0\.0\.0)?\s*[:=]?\s*([0-9]{2,5})""", RegexOption.IGNORE_CASE),
    Regex("""(?:port|Port)\s*[:= ]\s*([0-9]{2,5})"""),
    Regex("""(?:http\.server|server)\s+([0-9]{2,5})""")
)

private var lastDetectedPort = 0
private var lastDetectedTime = 0L

/**
 * Scans recent terminal buffer output for active localhost ports.
 */
fun detectPortFromTranscript(text: String, onPortDetected: ((Int) -> Unit)?) {
    if (onPortDetected == null) return
    val now = System.currentTimeMillis()
    val recent = text.takeLast(2500)
    for (regex in portRegexes) {
        val matches = regex.findAll(recent)
        val match = matches.lastOrNull()
        if (match != null) {
            val portStr = match.groupValues.getOrNull(1) ?: continue
            val port = portStr.toIntOrNull() ?: continue
            if (port in 80..65535 && port != 8080) {
                if (port != lastDetectedPort || now - lastDetectedTime > 4000) {
                    lastDetectedPort = port
                    lastDetectedTime = now
                    onPortDetected(port)
                    return
                }
            }
        }
    }
}

/**
 * Returns the best available shell for the device.
 */
fun getBestShell(context: Context): String {
    val termuxBin = File(context.filesDir, "usr/bin")
    val bash = File(termuxBin, "bash")
    val sh = File(termuxBin, "sh")
    return when {
        bash.exists() && bash.canExecute() && bash.length() > 10000 -> bash.absolutePath
        sh.exists() && sh.canExecute() -> sh.absolutePath
        File("/system/bin/sh").canExecute() -> "/system/bin/sh"
        else -> "/system/bin/sh"
    }
}

/**
 * Returns the best available working directory.
 */
fun getWorkingDirectory(context: Context): String {
    val termuxHome = File(context.filesDir, "home")
    if (!termuxHome.exists()) {
        termuxHome.mkdirs()
    }
    return termuxHome.absolutePath
}

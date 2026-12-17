package com.wiperspace.maas.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.termux.terminal.TerminalSession
import com.wiperspace.maas.engine.UbuntuState
import com.wiperspace.maas.ui.terminal.RealTerminalView
import com.wiperspace.maas.ui.terminal.TerminalTheme
import com.wiperspace.maas.ui.terminal.getBestShell
import com.wiperspace.maas.ui.terminal.getWorkingDirectory
import com.wiperspace.maas.ui.theme.MaaSEmerald
import com.wiperspace.maas.ui.theme.MaaSGreen
import com.wiperspace.maas.ui.theme.MaaSTextDim
import com.wiperspace.maas.ui.theme.MaaSTextMuted
import com.wiperspace.maas.ui.theme.MaaSWhite
import com.wiperspace.maas.viewmodel.MaaSViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

fun getActiveListeningPorts(): List<Int> {
    val ports = mutableListOf<Int>()

    for (procPath in listOf("/proc/net/tcp", "/proc/net/tcp6")) {
        try {
            val file = java.io.File(procPath)
            if (file.exists() && file.canRead()) {
                file.forEachLine { line ->
                    val parts = line.trim().split(Regex("\\s+"))
                    if (parts.size >= 4 && parts[3].equals("0A", ignoreCase = true)) {
                        val localAddress = parts[1]
                        val colonIndex = localAddress.indexOf(':')
                        if (colonIndex != -1) {
                            val portHex = localAddress.substring(colonIndex + 1)
                            val portInt = portHex.toIntOrNull(16)
                            if (portInt != null && portInt in 80..65535) {
                                ports.add(portInt)
                            }
                        }
                    }
                }
            }
        } catch (_: Exception) {}
    }

    val candidatePorts = listOf(80, 3000, 3001, 3306, 4000, 5000, 5173, 6379, 8000, 8080, 8081, 8888, 9000)
    for (port in candidatePorts) {
        if (!ports.contains(port)) {
            try {
                java.net.Socket().use { s ->
                    s.connect(java.net.InetSocketAddress("127.0.0.1", port), 20)
                    ports.add(port)
                }
            } catch (_: Exception) {}
        }
    }
    return ports.toList()
}


@Composable
fun EC2TerminalScreen(viewModel: MaaSViewModel, isActiveTab: Boolean = true) {
    val context = LocalContext.current
    val sdkState by viewModel.sdkState.collectAsState()
    val ubuntuState by viewModel.ubuntuState.collectAsState()
    val services by viewModel.services.collectAsState()
    val tunnelInfo by viewModel.tunnelInfo.collectAsState()
    val coroutineScope = rememberCoroutineScope()

    val tabs = viewModel.terminalTabs
    val activeTabId = viewModel.activeTerminalTabId
    val activeTab = tabs.find { it.id == activeTabId } ?: tabs.first()

    var activeSession by remember(activeTab.id, activeTab.sessionKey) { mutableStateOf(activeTab.session) }
    var isSessionActive by remember(activeTab.id, activeTab.sessionKey) { mutableStateOf(activeTab.session?.isRunning == true) }
    val terminalFontSize = viewModel.terminalFontSize
    val selectedTheme = viewModel.selectedTerminalTheme

    var ctrlActive by remember { mutableStateOf(false) }
    var altActive by remember { mutableStateOf(false) }

    var detectedPort by remember { mutableStateOf<Int?>(null) }
    var showPortBanner by remember { mutableStateOf(false) }
    var showCustomPortDialog by remember { mutableStateOf(false) }
    var showRestartDialog by remember { mutableStateOf(false) }
    var customPortInput by remember { mutableStateOf("") }
    var customServiceNameInput by remember { mutableStateOf("") }

    val detectedPortTunnelUrl = services.find { it.port == detectedPort }?.tunnelUrl
        ?: if (tunnelInfo.targetPort == detectedPort) tunnelInfo.publicUrl else null

    LaunchedEffect(isActiveTab) {
        if (!isActiveTab) return@LaunchedEffect
        while (isActive) {
            delay(2500)
            try {
                val listening = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    getActiveListeningPorts()
                }
                val candidate = listening.firstOrNull { it != 8080 && it in 1024..65535 }
                if (candidate != null) {
                    if (candidate != detectedPort) {
                        detectedPort = candidate
                        showPortBanner = true
                    }
                } else {
                    if (detectedPort != null && !listening.contains(detectedPort)) {
                        detectedPort = null
                        showPortBanner = false
                    }
                }
            } catch (_: Exception) {}
        }
    }

        val shellPath = "/system/bin/sh"
        val shellArgs = if (ubuntuState.isInstalled) {
            arrayOf("sh", viewModel.getUbuntuShellPath())
        } else {
            null
        }
        val workingDir = context.filesDir.absolutePath

        fun openSoftKeyboard() {
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager
            imm?.toggleSoftInput(android.view.inputmethod.InputMethodManager.SHOW_FORCED, 0)
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(com.wiperspace.maas.ui.theme.MaaSBackground)
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Text(
                text = "Terminal",
                color = MaaSWhite,
                fontSize = 28.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .width(3.dp)
                        .height(14.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(MaaSEmerald)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Ubuntu24 - PRoot session.",
                    color = MaaSTextMuted,
                    fontSize = 13.sp
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                tabs.forEach { tab ->
                    val isCurrent = tab.id == activeTab.id
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50.dp))
                        .background(if (isCurrent) MaaSEmerald else Color.Transparent)
                        .border(
                            1.dp,
                            if (isCurrent) MaaSEmerald else com.wiperspace.maas.ui.theme.MaaSSurfaceBorder,
                            RoundedCornerShape(50.dp)
                        )
                        .clickable {
                            viewModel.activeTerminalTabId = tab.id
                            activeSession = tab.session
                            isSessionActive = tab.session?.isRunning == true
                        }
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = tab.title,
                            color = if (isCurrent) Color(0xFF000000) else MaaSWhite,
                            fontSize = 13.sp,
                            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium
                            )

                        if (tabs.size > 1) {
                            Spacer(modifier = Modifier.width(6.dp))
                            Box(
                                modifier = Modifier
                                    .size(16.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (isCurrent) Color(0x33000000) else Color(
                                            0x22FFFFFF
                                        )
                                    )
                                    .clickable {
                                        viewModel.closeTerminalTab(tab.id)
                                        val remaining = viewModel.terminalTabs
                                        activeSession =
                                            remaining.find { it.id == viewModel.activeTerminalTabId }?.session
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Close Tab",
                                    tint = if (isCurrent) Color(0xFF000000) else MaaSWhite,
                                    modifier = Modifier.size(10.dp)
                                )
                            }
                        }
                    }
                }
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50.dp))
                        .border(
                            1.dp,
                            com.wiperspace.maas.ui.theme.MaaSSurfaceBorder,
                            RoundedCornerShape(50.dp)
                        )
                        .clickable {
                            viewModel.addTerminalTab()
                            activeSession = null
                            isSessionActive = false
                        }
                        .padding(horizontal = 18.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "+",
                        color = MaaSWhite,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                if (tabs.size > 1) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50.dp))
                            .border(1.dp, Color(0xFF451A1A), RoundedCornerShape(50.dp))
                            .background(Color(0xFF200E0E))
                            .clickable {
                                viewModel.closeTerminalTab(activeTab.id)
                                val remaining = viewModel.terminalTabs
                                activeSession =
                                    remaining.find { it.id == viewModel.activeTerminalTabId }?.session
                            }
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "-",
                            color = Color(0xFFEF4444),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(android.graphics.Color.parseColor(selectedTheme.bgHex)))
                    .border(
                        1.dp,
                        com.wiperspace.maas.ui.theme.MaaSSurfaceBorder,
                        RoundedCornerShape(16.dp)
                    )
                    .padding(8.dp)
            ) {
                if (!ubuntuState.isInstalled) {
                    UbuntuInstallCard (
                        ubuntuState = ubuntuState,
                        onInstallClick = {
                            viewModel.installUbuntu { success ->
                                if (success) {
                                    viewModel.terminalTabs = viewModel.terminalTabs.map { it.copy(sessionKey = it.sessionKey + 1) }
                                }
                            }
                        }
                    )
                } else if (sdkState.isInstalling) {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(32.dp),
                            color = MaaSEmerald,
                            strokeWidth = 2.dp
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = sdkState.installProgressText,
                            color = MaaSTextDim,
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                } else {
                    key (activeTab.id, activeTab.sessionKey) {
                        RealTerminalView (
                            modifier = Modifier.fillMaxSize(),
                            isVisible = isActiveTab,
                            shellPath = shellPath,
                            shellArgs = shellArgs,
                            workingDirectory = workingDir,
                            textSizeSp = terminalFontSize,
                            theme = selectedTheme,
                            ctrlActive = ctrlActive,
                            altActive = altActive,
                            existingSession = activeTab.session,
                            onPortDetected = { port ->
                                detectedPort = port
                                showPortBanner = true
                            },
                            onConsumeModifier = {
                                ctrlActive = false
                                altActive = false
                            },
                            onFontSizeChange = { newSize ->
                                viewModel.terminalFontSize = newSize
                            },
                            onTerminalReady = { session ->
                                activeTab.session = session
                                activeSession = session
                                isSessionActive = session.isRunning
                            }
                        )
                    }
                }
            }

            AnimatedVisibility(
                visible = showPortBanner && detectedPort != null,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                detectedPort?.let { port ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFF0F172A))
                            .border(1.dp, Color(0xFF1E293B), RoundedCornerShape(12.dp))
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f, fill = false)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Info,
                                    contentDescription = null,
                                    tint = MaaSGreen,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Port :$port detected",
                                    color = MaaSWhite,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = {
                                        customPortInput = port.toString()
                                        customServiceNameInput = "service-$port"
                                        showCustomPortDialog = true
                                    },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaaSGreen,
                                        contentColor = Color.Black
                                    ),
                                    shape = RoundedCornerShape(50.dp),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                    modifier = Modifier.height(34.dp)
                                ) {
                                    Text("Add Service", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }

                                IconButton(
                                    onClick = {showPortBanner = false},
                                    modifier = Modifier.size(24.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "Dismiss",
                                        tint = MaaSTextDim,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFF0D1219))
                    .border(1.dp, Color(0xFF1A222F), RoundedCornerShape(12.dp))
                    .padding(horizontal = 8.dp, vertical = 6.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFF17202C))
                            .border(1.dp, Color(0xFF263345), RoundedCornerShape(8.dp))
                            .clickable{(activeSession ?: activeTab.session)?.write("\u001b")}
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Text(text = "ESC", color = MaaSWhite, fontSize = 11.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                    }

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFF17202C))
                            .border(1.dp, Color(0xFF263345), RoundedCornerShape(8.dp))
                            .clickable { (activeSession ?: activeTab.session)?.write("\t") }
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Text(text = "TAB", color = MaaSWhite, fontSize = 11.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                    }

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFF2E1717))
                            .border(1.dp, Color(0xFFEF4444).copy(alpha = 0.8f), RoundedCornerShape(8.dp))
                            .clickable {
                                val session = activeSession ?: activeTab.session
                                session?.write("\u0003")
                            }
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = "Ctrl + C",
                            color = Color(0xFFFF6E6E),
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (ctrlActive) MaaSEmerald.copy(alpha = 0.25f) else Color(0xFF17202C))
                            .border(1.dp, if (ctrlActive) MaaSEmerald else Color(0xFF263345), RoundedCornerShape(8.dp))
                            .clickable { ctrlActive = !ctrlActive }
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = "CTRL",
                            color = if (ctrlActive) MaaSEmerald else MaaSWhite,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    if (ctrlActive) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaaSEmerald.copy(alpha = 0.35f))
                                .border(1.dp, MaaSEmerald, RoundedCornerShape(8.dp))
                                .clickable{
                                    val session = activeSession ?: activeTab.session
                                    session?.write("\u0003")
                                    session?.write("\u0003")
                                    ctrlActive = false
                                }
                                .padding(horizontal = 11.dp, vertical = 8.dp)
                        ) {
                            Text(
                                text = "C (Stop)",
                                color = MaaSEmerald,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (altActive) Color(0xFF58A6FF).copy(alpha = 0.25f) else Color(0xFF17202C))
                            .border(1.dp, if (altActive) Color(0xFF58A6FF) else Color(0xFF263345), RoundedCornerShape(8.dp))
                            .clickable{altActive = !altActive}
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = "ALT",
                            color = if (altActive) Color(0xFF58A6FF) else MaaSWhite,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    listOf(
                        Pair("←", "\u001b[D"),
                        Pair("↑", "\u001b[A"),
                        Pair("↓", "\u001b[B"),
                        Pair("→", "\u001b[C")
                    ).forEach { (label, code) ->
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color(0xFF17202C))
                                .border(1.dp, Color(0xFF263345), RoundedCornerShape(8.dp))
                                .clickable{(activeSession ?: activeTab.session)?.write(code)}
                                .padding(horizontal = 14.dp, vertical = 8.dp)
                        ) {
                            Text(text = label, color = MaaSWhite, fontSize = 13.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                        }
                    }

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFF17202C))
                            .border(1.dp, Color(0xFF263345), RoundedCornerShape(8.dp))
                            .clickable{openSoftKeyboard()}
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Keyboard,
                            contentDescription = "Toggle Keyboard",
                            tint = MaaSWhite,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }

        if (showCustomPortDialog) {
            AlertDialog(
                onDismissRequest = { showCustomPortDialog = false },
                title = {
                    Text(
                        text = "Tunnel Ubuntu Port",
                        color = MaaSWhite,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 15.sp
                    )
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "Enter any localhost port running inside your Ubuntu container to expose it publicly via Cloudflare Tunnel.",
                            color = MaaSTextDim,
                            fontSize = 12.sp
                        )
                        OutlinedTextField(
                            value = customPortInput,
                            onValueChange = { customPortInput = it.filter { char -> char.isDigit() } },
                            label = { Text("Localhost Port (e.g. 8000, 3000, 5000)") },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = MaaSWhite,
                                unfocusedTextColor = MaaSWhite,
                                focusedBorderColor = MaaSEmerald,
                                unfocusedBorderColor = Color(0xFF2E384D)
                            )
                        )
                        OutlinedTextField(
                            value = customServiceNameInput,
                            onValueChange = { customServiceNameInput = it },
                            label = { Text("Service Name (optional)") },
                            placeholder = { Text("e.g. My Python API") },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = MaaSWhite,
                                unfocusedBorderColor = Color(0xFF2E384D),
                                focusedBorderColor = MaaSEmerald,
                                unfocusedTextColor = MaaSWhite
                            )
                        )
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            val port = customPortInput.toIntOrNull()
                            if (port != null && port in 1..65535) {
                                val name = customServiceNameInput.ifBlank { "Ubuntu Service :$port" }
                                viewModel.addPortToServicesAndTunnel(port, name)
                                showCustomPortDialog = false
                                customPortInput = ""
                                customServiceNameInput = ""
                                Toast.makeText(context, "Tunneling localhost:$port via Cloudflare...", Toast.LENGTH_SHORT).show()
                            } else {
                                Toast.makeText(context, "Please enter a valid port (1 - 65535)", Toast.LENGTH_SHORT).show()
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = MaaSEmerald)
                    ) {
                        Text("Add & Tunnel", color = Color.Black, fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    OutlinedButton(onClick = { showCustomPortDialog = false }) {
                        Text("Cancel", color = MaaSWhite)
                    }
                },
                containerColor = Color(0xFF141820)
            )
        }

        if (showRestartDialog) {
            AlertDialog(
                onDismissRequest = { showRestartDialog = false },
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = null,
                            tint = Color(0xFFF87171),
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Restart Ubuntu Machine",
                            color = MaaSWhite,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                },
                text = {
                    Text(
                        text = "This will terminate all running container processes, clear all package manager locks (/var/lib/dpkg/lock), auto-heal pending packages, and reboot into a fresh Ubuntu shell.",
                        color = MaaSTextDim,
                        fontSize = 13.sp
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            showRestartDialog = false
                            viewModel.restartUbuntuMachine {
                                Toast.makeText(context, "Ubuntu machine restarted & locks cleared", Toast.LENGTH_SHORT).show()
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626))
                    ) {
                        Text("Restart Now", color = Color.White, fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    OutlinedButton(
                        onClick = { showRestartDialog = false },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaaSWhite)
                    ) {
                        Text("Cancel")
                    }
                },
                containerColor = Color(0xFF141820),
                shape = RoundedCornerShape(12.dp)
            )
        }
}

@Composable
private fun QuickCommandChip(
    label: String,
    cmd: String,
    activeSession: TerminalSession?
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(Color(0xFF151C28))
            .border(1.dp, Color(0xFF253147), RoundedCornerShape(4.dp))
            .clickable { activeSession?.write(cmd) }
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Text(
            text = label,
            color = Color(0xFF8B949E),
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun UbuntuInstallCard(
    ubuntuState: UbuntuState,
    onInstallClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp)
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0xFF0F141D))
                .border(1.dp, Color(0xFF1E2838), RoundedCornerShape(12.dp))
                .padding(20.dp)
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(MaaSEmerald.copy(alpha = 0.15f))
                        .border(1.dp, MaaSEmerald.copy(alpha = 0.4f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Layers,
                        contentDescription = null,
                        tint = MaaSEmerald,
                        modifier = Modifier.size(28.dp)
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = "Ubuntu 24.04 LTS (PRoot)",
                    color = MaaSWhite,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )

                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "High-performance minimal glibc Linux rootfs (29 MB) running in PRoot user-space chroot. Fixed Android dpkg/apt issues and enabled full Linux package support.",
                    color = MaaSTextDim,
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center,
                    lineHeight = 18.sp
                )

                Spacer(modifier = Modifier.height(16.dp))

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xFF080B10))
                        .border(1.dp, Color(0xFF161E2C), RoundedCornerShape(8.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FeatureCheckRow("Standard Ubuntu APT package manager (apt install python3, nodejs, etc.)")
                    FeatureCheckRow("Full glibc userland runtime (no Android libc bionic limitations)")
                    FeatureCheckRow("Native container runtime support (podman / docker cli ready)")
                    FeatureCheckRow("Integrated port binding with Cloudflare Tunnel & Android Host")
                }

                Spacer(modifier = Modifier.height(20.dp))

                if (ubuntuState.isInstalling) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        LinearProgressIndicator(
                            progress = { ubuntuState.progressPercent / 100f },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp)),
                            color = MaaSEmerald,
                            trackColor = Color(0xFF1C2433)
                        )
                        Spacer(modifier = Modifier.height(12.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = ubuntuState.statusMessage,
                                color = MaaSEmerald,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "${ubuntuState.progressPercent}%",
                                color = MaaSEmerald,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                } else {
                    if (ubuntuState.error != null) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color(0xFF2A1515))
                                .border(1.dp, Color(0xFF5A2525), RoundedCornerShape(6.dp))
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.Warning,
                                contentDescription = null,
                                tint = Color(0xFFFF6B6B),
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = ubuntuState.error,
                                color = Color(0xFFFF8F8F),
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                        Spacer(modifier = Modifier.height(14.dp))
                    }
                    Button(
                        onClick = onInstallClick,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp),
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaaSEmerald,
                            contentColor = Color(0xFF0A1017)
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Default.Download,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "1-Click Install Ubuntu 24.04 (~29MB)",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FeatureCheckRow(text: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Default.CheckCircle,
            contentDescription = null,
            tint = MaaSEmerald,
            modifier = Modifier.size(14.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = text,
            color = Color(0xFFC9D1D9),
            fontSize = 11.sp,
            lineHeight = 15.sp
        )
    }
}





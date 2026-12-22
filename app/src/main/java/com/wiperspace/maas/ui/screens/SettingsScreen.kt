package com.wiperspace.maas.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wiperspace.maas.engine.CloudflareConfig
import com.wiperspace.maas.engine.KeepAliveSettings
import com.wiperspace.maas.engine.TermuxSDKState
import com.wiperspace.maas.engine.TunnelInfo
import com.wiperspace.maas.engine.TunnelMode
import com.wiperspace.maas.engine.TunnelStatus
import com.wiperspace.maas.engine.UbuntuState
import com.wiperspace.maas.model.LogEntry
import com.wiperspace.maas.ui.components.DeploymentSuccessDialog
import com.wiperspace.maas.ui.theme.MaaSAmber
import com.wiperspace.maas.ui.theme.MaaSCrimson
import com.wiperspace.maas.ui.theme.MaaSEmerald
import com.wiperspace.maas.ui.theme.MaaSSurfaceBorder
import com.wiperspace.maas.ui.theme.MaaSSurfaceCard
import com.wiperspace.maas.ui.theme.MaaSTextDim
import com.wiperspace.maas.ui.theme.MaaSTextMuted
import com.wiperspace.maas.ui.theme.MaaSWhite
import com.wiperspace.maas.viewmodel.MaaSViewModel

@Composable
fun SettingsScreen(viewModel: MaaSViewModel) {
    val context = LocalContext.current
    val metrics by viewModel.metrics.collectAsState()
    val sdkState by viewModel.sdkState.collectAsState()
    val cfConfig by viewModel.cfConfig.collectAsState()
    val tunnelInfo by viewModel.tunnelInfo.collectAsState()
    val logs by viewModel.logs.collectAsState()
    val ubuntuState by viewModel.ubuntuState.collectAsState()
    val keepAliveSettings by viewModel.keepAliveSettings.collectAsState()
    val isInternetAvailable by viewModel.isInternetAvailable.collectAsState()
    var isBatteryOptimized by remember {
        mutableStateOf(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
                pm?.isIgnoringBatteryOptimizations(context.packageName) == true
            } else true
        )
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
                isBatteryOptimized = pm?.isIgnoringBatteryOptimizations(context.packageName) == true
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    var activeDetailSheet by remember { mutableStateOf<String?>("keepalive") } // "keepalive", "termux", "ubuntu", "tunnel", "logs"

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(com.wiperspace.maas.ui.theme.MaaSBackground)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Text(
            text = "Settings",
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
                text = "Runtime, tunnels & diagnostics.",
                color = MaaSTextMuted,
                fontSize = 13.sp
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(MaaSSurfaceCard)
                .border(1.dp, MaaSSurfaceBorder, RoundedCornerShape(18.dp))
                .padding(vertical = 4.dp, horizontal = 16.dp)
        ) {
            Column {
                SettingItemRow(
                    icon = Icons.Default.Terminal,
                    title = "Termux Linux",
                    subtitle = if (sdkState.isBootstrapped) "Bootstrapped & ready" else "Ready (Core Userland Active)",
                    badgeText = "Active",
                    hasChevron = false,
                    onClick = { activeDetailSheet = if (activeDetailSheet == "termux") null else "termux" }
                )
                SettingDivider()

                SettingItemRow(
                    icon = Icons.Default.Layers,
                    title = "Ubuntu 24 Container",
                    subtitle = if (ubuntuState.isInstalled) "PRoot - Running" else "PRoot - Available to install",
                    badgeText = if (ubuntuState.isInstalled) "Active" else "Install",
                    hasChevron = false,
                    onClick = { activeDetailSheet = if (activeDetailSheet == "ubuntu") null else "ubuntu" }
                )
                SettingDivider()

                val webUrl = "${metrics.localIpAddress}:8080"
                SettingItemRow(
                    icon = Icons.Default.Computer,
                    title = "Desktop Web Console",
                    subtitle = webUrl,
                    badgeText = null,
                    hasChevron = true,
                    onClick = {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(ClipData.newPlainText("Web Console", "http://$webUrl"))
                        Toast.makeText(context, "Copied http://$webUrl", Toast.LENGTH_SHORT).show()
                    }
                )
                SettingDivider()

                SettingItemRow(
                    icon = Icons.Default.CloudQueue,
                    title = "Cloudflare Tunnel",
                    subtitle = if (tunnelInfo.status == TunnelStatus.CONNECTED) "Connected - ${tunnelInfo.publicUrl ?: "Live"}" else "Quick Tunnel mode",
                    badgeText = null,
                    hasChevron = true,
                    onClick = { activeDetailSheet = if (activeDetailSheet == "tunnel") null else "tunnel" }
                )
                SettingDivider()

                SettingItemRow(
                    icon = Icons.Default.Security,
                    title = "24h Keep-Alive & Auto-Resume",
                    subtitle = buildString {
                        append(if (isInternetAvailable) "Internet connected" else "Offline - waiting for Wi-Fi")
                        if (keepAliveSettings.resumeOnInternet) append(" • Auto-resume on")
                    },
                    badgeText = if (keepAliveSettings.force24HourRun) "24h On" else "Off",
                    hasChevron = true,
                    onClick = { activeDetailSheet = if (activeDetailSheet == "keepalive") null else "keepalive" }
                )
                SettingDivider()

                SettingItemRow(
                    icon = Icons.Default.Storage,
                    title = "Backup & Logs",
                    subtitle = "Snapshots and system logs",
                    badgeText = null,
                    hasChevron = true,
                    onClick = { activeDetailSheet = if (activeDetailSheet == "logs") null else "logs" }
                )
            }
        }

        Spacer(modifier = Modifier.height(24.dp))

        Button(
            onClick = {
                val fullDump = logs.joinToString("\n") { "[${it.level}] ${it.message}" }
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("System Logs", fullDump))
                Toast.makeText(context, "Exported ${logs.size} log lines to clipboard!", Toast.LENGTH_LONG).show()
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
            shape = RoundedCornerShape(50.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaaSEmerald,
                contentColor = Color(0xFF000000)
            )
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Download,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Export System Logs",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        Spacer(modifier = Modifier.height(20.dp))

        when (activeDetailSheet) {
            "keepalive" -> {
                BackgroundHostingSection(
                    viewModel = viewModel,
                    keepAliveSettings = keepAliveSettings,
                    isInternetAvailable = isInternetAvailable,
                    isBatteryOptimized = isBatteryOptimized
                )
                Spacer(modifier = Modifier.height(16.dp))
            }
            "termux" -> {
                TermuxSubsystemSection(
                    sdkState = sdkState,
                    onInstallBootstrap = { viewModel.installTermuxBootstrap() }
                )
                Spacer(modifier = Modifier.height(16.dp))
            }
            "ubuntu" -> {
                UbuntuContainerSection(
                    ubuntuState = ubuntuState,
                    onInstallUbuntu = { viewModel.installUbuntu() }
                )
                Spacer(modifier = Modifier.height(16.dp))
            }
            "tunnel" -> {
                CloudflareTunnelSection(
                    viewModel = viewModel,
                    cfConfig = cfConfig,
                    tunnelInfo = tunnelInfo,
                    sdkState = sdkState
                )
                Spacer(modifier = Modifier.height(16.dp))
            }
            "logs" -> {
                TelemetryDiagnosticsSection(
                    logs = logs,
                    viewModel = viewModel
                )
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun SettingDivider() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(Color(0xFF161E29))
    )
}

@Composable
private fun SettingItemRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    badgeText: String?,
    hasChevron: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable{onClick()}
            .padding(vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f, fill = false)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(androidx.compose.foundation.shape.CircleShape)
                    .background(Color(0xFF132B1F))
                    .border(1.dp, Color(0xFF1E5034), androidx.compose.foundation.shape.CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaaSEmerald,
                    modifier = Modifier.size(20.dp)
                )
            }

            Spacer(modifier = Modifier.width(14.dp))
            Column {
                Text(
                    text = title,
                    color = MaaSWhite,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    color = MaaSTextDim,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (badgeText != null) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50.dp))
                    .background(MaaSEmerald)
                    .padding(horizontal = 14.dp, vertical = 5.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = badgeText,
                    color = Color(0xFF000000),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        } else if (hasChevron) {
            Text(
                text = ">",
                color = MaaSTextDim,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(end = 4.dp)
            )
        }
    }
}

@Composable
private fun TermuxSubsystemSection(
    sdkState: TermuxSDKState,
    onInstallBootstrap: () -> Unit
) {
    val context = LocalContext.current

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(MaaSSurfaceCard)
            .border(1.dp, MaaSSurfaceBorder, RoundedCornerShape(10.dp))
            .padding(14.dp)
    ) {
        Column {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f, fill = false)
                ) {
                    Icon(imageVector = Icons.Default.Terminal, contentDescription = null, tint = MaaSWhite, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Termux Core Subsystem",
                        color = MaaSWhite,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(modifier = Modifier.width(8.dp))

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color(0xFF1C1C1C))
                        .border(1.dp, Color(0xFF2E2E2E), RoundedCornerShape(4.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = "EMBEDDED",
                        color = MaaSTextMuted,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = "MaaS embeds the open-source Termux POSIX Linux engine directly into the application. Native binary execution, POSIX environment variables, and process lifecycle management run self-contained.",
                color = MaaSTextMuted,
                fontSize = 11.sp,
                lineHeight = 16.sp
            )
            Spacer(modifier = Modifier.height(10.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color(0xFF000000))
                    .border(1.dp, Color(0xFF1F1F1F), RoundedCornerShape(6.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                SettingDetailRow(label = "Engine Type", value = "Direct Termux POSIX Subsystem")
                SettingDetailRow(label = "Rootfs Status", value = if (sdkState.isBootstrapped) "Full Termux Rootfs Active" else "Ready (Core Userland active)")
                SettingDetailRow(label = "Hardware Arch", value = "${sdkState.arch} (Android Linux)")
                SettingDetailRow(label = "Home Directory", value = sdkState.homePath)
                SettingDetailRow(label = "Process Status", value = "${sdkState.activeProcessesCount} active / ${sdkState.totalExecutions} total runs")
                SettingDetailRow(label = "External Dependency", value = "None (Self-Contained)")
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (!sdkState.isBootstrapped) {
                    Button(
                        onClick = onInstallBootstrap,
                        shape = RoundedCornerShape(4.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MaaSWhite, contentColor = Color(0xFF000000)),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        enabled = !sdkState.isInstalling
                    ) {
                        Text(text = if (sdkState.isInstalling) "Installing..." else "Install Full Rootfs", fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                } else {
                    Spacer(modifier = Modifier.width(1.dp))
                }
                Text(
                    text = "View Termux Project (GitHub)",
                    color = MaaSTextDim,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.clickable {
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/termux/termux-app"))
                        context.startActivity(intent)
                    }
                )
            }
        }
    }
}

@Composable
private fun UbuntuContainerSection(
    ubuntuState: UbuntuState,
    onInstallUbuntu: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(MaaSSurfaceCard)
            .border(1.dp, MaaSSurfaceBorder, RoundedCornerShape(10.dp))
            .padding(14.dp)
    ) {
        Column {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f, fill = false)
                ) {
                    Icon(imageVector = Icons.Default.Layers, contentDescription = null, tint = MaaSEmerald, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Ubuntu 24.04 PRoot Container",
                        color = MaaSWhite,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(if (ubuntuState.isInstalled) MaaSEmerald.copy(alpha = 0.2f) else Color(0xFF1C1C1C))
                        .border(1.dp, if (ubuntuState.isInstalled) MaaSEmerald else Color(0xFF2E2E2E), RoundedCornerShape(4.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = if (ubuntuState.isInstalled) "Active GLIBC" else "AVAILABLE",
                        color = if (ubuntuState.isInstalled) MaaSEmerald else MaaSTextMuted,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Runs Canonical Ubuntu 24.04 LTS (Noble) userland in user-space via PRoot. " +
                    "Delivers full glibc support and native APT packages (Python 3, Node.js, Podman/Docker) without " +
                    "modifying system partitions.",
                color = MaaSTextMuted,
                fontSize = 11.sp,
                lineHeight = 16.sp
            )
            Spacer(modifier = Modifier.height(10.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color(0xFF000000))
                    .border(1.dp, Color(0xFF1F1F1F), RoundedCornerShape(6.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                SettingDetailRow(label = "Distribution", value = ubuntuState.version)
                SettingDetailRow(label = "Container Status", value = if (ubuntuState.isInstalled) "Installed & Configured" else "Ready to Install (~29MB)")
                SettingDetailRow(label = "Virtualization", value = "PRoot User-Space Chroot (glibc 2.39)")
                SettingDetailRow(label = "Container Rootfs", value = ubuntuState.rootfsPath)
            }
            Spacer(modifier = Modifier.height(8.dp))
            if (!ubuntuState.isInstalled) {
                Button(
                    onClick = onInstallUbuntu,
                    shape = RoundedCornerShape(4.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MaaSEmerald, contentColor = Color(0xFF000000)),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                    enabled = !ubuntuState.isInstalling
                ) {
                    Text(
                        text = if (ubuntuState.isInstalling) "${ubuntuState.progressPercent}% Installing..." else "Install Ubuntu Container (29 MB)",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(imageVector = Icons.Default.CheckCircle, contentDescription = null, tint = MaaSEmerald, modifier = Modifier.size(13.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Container ready in Terminal tab",
                            color = MaaSEmerald,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    Button(
                        onClick = onInstallUbuntu,
                        shape = RoundedCornerShape(4.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1C222E), contentColor = MaaSWhite),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        enabled = !ubuntuState.isInstalling
                    ) {
                        Text(text = "Reinstall", fontSize = 10.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun DesktopWebConsoleSection(localIpAddress: String) {
    val context = LocalContext.current
    val webConsoleUrl = "http://${localIpAddress}:8080"

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(MaaSSurfaceCard)
            .border(1.dp, MaaSSurfaceBorder, RoundedCornerShape(10.dp))
            .padding(14.dp)
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(imageVector = Icons.Default.Computer, contentDescription = null, tint = MaaSWhite, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Desktop Web Console",
                    color = MaaSWhite,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Manage your phone server from any laptop browser on the local Wi-Fi or over a tunnel",
                color = MaaSTextMuted,
                fontSize = 11.sp
            )

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color(0xFF000000))
                    .border(1.dp, Color(0xFF1F1F1F), RoundedCornerShape(6.dp))
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = webConsoleUrl,
                    color = MaaSWhite,
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.weight(1f)
                )

                Button(
                    onClick = {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(ClipData.newPlainText("Web Console", webConsoleUrl))
                        Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
                    },
                    shape = RoundedCornerShape(4.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1F1F1F), contentColor = MaaSWhite),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    Text(text = "Copy", fontSize = 10.sp)
                }
            }
        }
    }
}

@Composable
private fun CloudflareTunnelSection(
    viewModel: MaaSViewModel,
    cfConfig: CloudflareConfig,
    tunnelInfo: TunnelInfo,
    sdkState: TermuxSDKState
) {
    val context = LocalContext.current
    var cfApiToken by remember { mutableStateOf(cfConfig.apiToken) }
    var cfCustomDomain by remember { mutableStateOf(cfConfig.customDomain) }
    var cfTunnelToken by remember { mutableStateOf(cfConfig.tunnelToken) }
    var cfAccountId by remember { mutableStateOf(cfConfig.accountId) }
    var isVerifying by remember { mutableStateOf(false) }
    var verifyResult by remember { mutableStateOf<String?>(null) }
    var selectedMode by remember { mutableStateOf(cfConfig.mode) }

    val connectedZones = viewModel.getConnectedZones()
    val services by viewModel.services.collectAsState()

    var isSyncingZones by remember { mutableStateOf(false) }
    LaunchedEffect(cfConfig.apiToken) {
        if (cfConfig.apiToken.isNotBlank() && connectedZones.isEmpty()) {
            isSyncingZones = true
            viewModel.refreshCloudflareZones { _, _, _ -> isSyncingZones = false }
        }
    }

    var selectedZoneIndex by remember { mutableStateOf(0) }
    var useSubdomain by remember { mutableStateOf(true) }
    var subdomainInput by remember {
        mutableStateOf(
            if (cfConfig.customDomain.contains(".")) {
                cfConfig.customDomain.substringBefore(".")
            } else {
                "maas"
            }
        )
    }
    var isCustomPortSelected by remember { mutableStateOf(false) }
    var selectedPort by remember { mutableStateOf(3000) }
    var customPortInput by remember { mutableStateOf("3000") }
    var isCustomApexSelected by remember { mutableStateOf(false) }
    var customApexManual by remember { mutableStateOf("") }

    var isAutoDeploying by remember { mutableStateOf(false) }
    var deployProgressText by remember { mutableStateOf("") }
    var celebrationUrl by remember { mutableStateOf<String?>(null) }
    var showAdvancedCredentials by remember { mutableStateOf(false) }
    val managedDnsRecords by viewModel.managedDnsRecords.collectAsState()
    var showConflictDialog by remember { mutableStateOf(false) }
    var conflictingRecord by remember { mutableStateOf<com.wiperspace.maas.engine.CloudflareDnsRecord?>(null) }

    val activeZone = if (connectedZones.isNotEmpty() && !isCustomApexSelected) {
        connectedZones.getOrNull(selectedZoneIndex) ?: connectedZones.first()
    } else {
        com.wiperspace.maas.engine.CloudflareZone(
            id = "",
            name = customApexManual.trim().ifBlank {
                if (cfCustomDomain.isNotBlank()) cfCustomDomain.substringAfter(".", cfCustomDomain) else "example.com"
            },
            status = "active"
        )
    }

    val cleanSub = subdomainInput.trim().lowercase().removePrefix(".").removeSuffix(".")
    val previewFullDomain = if (useSubdomain && cleanSub.isNotBlank()) {
        "$cleanSub.${activeZone.name}"
    } else {
        activeZone.name
    }

    val effectivePort = if (isCustomPortSelected) {
        customPortInput.toIntOrNull() ?: 3000
    } else {
        selectedPort
    }
    val targetServiceName = services.find { it.port == effectivePort }?.name

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(MaaSSurfaceCard)
            .border(1.dp, MaaSSurfaceBorder, RoundedCornerShape(10.dp))
            .padding(14.dp)
    ) {
        Column {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f, fill = false)
                ) {
                    Icon(imageVector = Icons.Default.CloudQueue, contentDescription = null, tint = MaaSWhite, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Cloudflare Tunnel",
                        color = MaaSWhite,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(modifier = Modifier.width(8.dp))

                val statusColor = when (tunnelInfo.status) {
                    TunnelStatus.CONNECTED -> MaaSEmerald
                    TunnelStatus.CONNECTING -> MaaSAmber
                    TunnelStatus.ERROR -> MaaSCrimson
                    else -> MaaSTextDim
                }
                val statusText = when (tunnelInfo.status) {
                    TunnelStatus.CONNECTED -> "ONLINE"
                    TunnelStatus.CONNECTING -> "CONNECTING"
                    TunnelStatus.ERROR -> "ERROR"
                    else -> "OFFLINE"
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(statusColor.copy(alpha = 0.15f))
                        .border(1.dp, statusColor.copy(alpha = 0.4f), RoundedCornerShape(4.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = statusText,
                        color = statusColor,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Bypass CGNAT. Expose services publicly over encrypted Cloudflare tunnel.",
                color = MaaSTextMuted,
                fontSize = 11.sp
            )

            Spacer(modifier = Modifier.height(10.dp))
            val hasCloudflared = sdkState.hasCloudflared || viewModel.hasCloudflaredBinary()
            val isCfInstalling = sdkState.isCloudflaredInstalling

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color(0xFF0F141C))
                    .border(1.dp, Color(0xFF1E2838), RoundedCornerShape(6.dp))
                    .padding(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(text = "Cloudflared Binary", color = MaaSWhite, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            text = when {
                                hasCloudflared -> "Installed (Official Static Binary)"
                                isCfInstalling -> sdkState.cloudflaredProgressText.ifEmpty { "Downloading Cloudflared..." }
                                else -> "Not installed (required for tunnel)"
                            },
                            color = when {
                                hasCloudflared -> MaaSEmerald
                                isCfInstalling -> MaaSAmber
                                else -> MaaSCrimson
                            },
                            fontSize = 10.sp,
                            fontWeight = if (isCfInstalling) FontWeight.SemiBold else FontWeight.Normal
                        )
                    }
                    Button(
                        onClick = { viewModel.installCloudflared() },
                        shape = RoundedCornerShape(4.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (hasCloudflared) Color(0xFF1A1A1A) else MaaSWhite,
                            contentColor = if (hasCloudflared) MaaSTextMuted else Color(0xFF000000)
                        ),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        enabled = !isCfInstalling && !hasCloudflared
                    ) {
                        Text(
                            text = when {
                                isCfInstalling -> "Downloading..."
                                hasCloudflared -> "Installed"
                                else -> "Install"
                            },
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                if (isCfInstalling) {
                    Spacer(modifier = Modifier.height(8.dp))
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp)),
                        color = MaaSEmerald,
                        trackColor = Color(0xFF161E2C)
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    TunnelMode.QUICK_TUNNEL to "Quick Tunnel",
                    TunnelMode.CUSTOM_DOMAIN to "Custom Domain"
                ).forEach { (mode, label) ->
                    val isSelected = selectedMode == mode
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (isSelected) MaaSWhite else Color(0xFF1A1A1A))
                            .border(
                                1.dp,
                                if (isSelected) MaaSWhite else MaaSSurfaceBorder,
                                RoundedCornerShape(6.dp)
                            )
                            .clickable { selectedMode = mode }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = label,
                                color = if (isSelected) Color(0xFF000000) else MaaSTextMuted,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (mode == TunnelMode.QUICK_TUNNEL) "*.trycloudflare.com" else "your-domain.com",
                                color = if (isSelected) Color(0xFF444444) else MaaSTextDim,
                                fontSize = 9.sp
                            )
                        }
                    }
                }
            }

            if (selectedMode == TunnelMode.CUSTOM_DOMAIN) {
                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (cfConfig.apiToken.isNotBlank()) Color(0xFF0C1927) else Color(0xFF161C26))
                        .border(1.dp, if (cfConfig.apiToken.isNotBlank()) Color(0xFF1D4ED8).copy(alpha = 0.5f) else Color(0xFF263346), RoundedCornerShape(6.dp))
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Public,
                            contentDescription = null,
                            tint = if (cfConfig.apiToken.isNotBlank()) Color(0xFF38BDF8) else MaaSTextDim,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (cfConfig.apiToken.isNotBlank()) {
                                "Cloudflare Active - ${connectedZones.size} domain(s) connected"
                            } else {
                                "No Cloudflare API Token Connected"
                            },
                            color = if (cfConfig.apiToken.isNotBlank()) Color(0xFFE0F2FE) else MaaSTextDim,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    if (cfConfig.apiToken.isNotBlank()) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(Color(0xFF1E3A5A))
                                .clickable {
                                    isSyncingZones = true
                                    viewModel.refreshCloudflareZones { success, zones, msg ->
                                        isSyncingZones = false
                                        Toast.makeText(context, if (success) "Fetched ${zones.size} domain(s)" else msg, Toast.LENGTH_SHORT).show()
                                    }
                                }
                                .padding(horizontal = 6.dp, vertical = 3.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (isSyncingZones) {
                                    CircularProgressIndicator(modifier = Modifier.size(10.dp), color = Color(0xFF38BDF8), strokeWidth = 1.5.dp)
                                } else {
                                    Icon(Icons.Default.Refresh, contentDescription = "Sync", tint = Color(0xFF38BDF8), modifier = Modifier.size(10.dp))
                                }
                                Spacer(modifier = Modifier.width(3.dp))
                                Text(text = "Re-sync", color = Color(0xFF38BDF8), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                if (cfConfig.apiToken.isEmpty()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(text = "CLOUDFLARE API TOKEN", color = MaaSTextDim, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = cfApiToken,
                            onValueChange = { cfApiToken = it; verifyResult = null },
                            modifier = Modifier.weight(1f),
                            placeholder = { Text("Paste API token (e.g. cfat_...)", color = MaaSTextDim, fontSize = 11.sp) },
                            shape = RoundedCornerShape(6.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = MaaSWhite,
                                unfocusedBorderColor = MaaSSurfaceBorder,
                                focusedTextColor = MaaSWhite,
                                unfocusedTextColor = MaaSWhite
                            ),
                            singleLine = true,
                            textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                        )
                        Button(
                            onClick = {
                                isVerifying = true
                                verifyResult = null
                                viewModel.verifyCloudflareToken(cfApiToken) { success, msg ->
                                    isVerifying = false
                                    verifyResult = if (success) "Verified: $msg" else "Error: $msg"
                                }
                            },
                            shape = RoundedCornerShape(4.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = MaaSWhite, contentColor = Color(0xFF000000)),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                            enabled = cfApiToken.isNotBlank() && !isVerifying
                        ) {
                            Text(
                                text = if (isVerifying) "..." else "Verify",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    verifyResult?.let { res ->
                        val isSuccess = res.startsWith("Verified")
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = res,
                            color = if (isSuccess) MaaSEmerald else MaaSCrimson,
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Text(text = "1. TARGET APEX DOMAIN", color = Color(0xFF94A3B8), fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                Spacer(modifier = Modifier.height(4.dp))

                if (connectedZones.isNotEmpty()) {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        itemsIndexed(connectedZones) { idx, z ->
                            val isSel = !isCustomApexSelected && selectedZoneIndex == idx
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(if (isSel) Color(0xFF1D4ED8) else Color(0xFF0F172A))
                                    .border(1.dp, if (isSel) Color(0xFF60A5FA) else Color(0xFF1E293B), RoundedCornerShape(4.dp))
                                    .clickable {
                                        selectedZoneIndex = idx
                                        isCustomApexSelected = false
                                    }
                                    .padding(horizontal = 8.dp, vertical = 5.dp)
                            ) {
                                Text(
                                    text = z.name,
                                    color = if (isSel) MaaSWhite else MaaSTextDim,
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal
                                )
                            }
                        }
                        item {
                            val isSel = isCustomApexSelected
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(if (isSel) Color(0xFF1D4ED8) else Color(0xFF0F172A))
                                    .border(1.dp, if (isSel) Color(0xFF60A5FA) else Color(0xFF1E293B), RoundedCornerShape(4.dp))
                                    .clickable { isCustomApexSelected = true }
                                    .padding(horizontal = 8.dp, vertical = 5.dp)
                            ) {
                                Text(
                                    text = "+ Custom Apex",
                                    color = if (isSel) MaaSWhite else MaaSTextDim,
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal
                                )
                            }
                        }
                    }

                    if (isCustomApexSelected) {
                        Spacer(modifier = Modifier.height(6.dp))
                        OutlinedTextField(
                            value = customApexManual,
                            onValueChange = { customApexManual = it },
                            placeholder = { Text("e.g. yourdomain.com", color = MaaSTextDim, fontSize = 11.sp) },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(6.dp),
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = Color(0xFF60A5FA),
                                unfocusedBorderColor = Color(0xFF1E293B),
                                focusedTextColor = MaaSWhite,
                                unfocusedTextColor = MaaSWhite
                            )
                        )
                    }
                } else {
                    OutlinedTextField(
                        value = customApexManual,
                        onValueChange = { customApexManual = it },
                        placeholder = { Text("e.g. example.com", color = MaaSTextDim, fontSize = 11.sp) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(6.dp),
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Color(0xFF60A5FA),
                            unfocusedBorderColor = Color(0xFF1E293B),
                            focusedTextColor = MaaSWhite,
                            unfocusedTextColor = MaaSWhite
                        )
                    )
                }

                    Spacer(modifier = Modifier.height(10.dp))

                Text(text = "2. DO YOU NEED A SUBDOMAIN?", color = Color(0xFF94A3B8), fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (useSubdomain) Color(0xFF064E3B) else Color(0xFF0F172A))
                            .border(1.dp, if (useSubdomain) Color(0xFF10B981) else Color(0xFF1E293B), RoundedCornerShape(6.dp))
                            .clickable { useSubdomain = true }
                            .padding(horizontal = 8.dp, vertical = 7.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = "Yes, Subdomain",
                                color = if (useSubdomain) Color(0xFF34D399) else MaaSTextDim,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "e.g. maas.${activeZone.name}",
                                color = if (useSubdomain) Color(0xFFA7F3D0) else MaaSTextMuted,
                                fontSize = 9.sp
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (!useSubdomain) Color(0xFF064E3B) else Color(0xFF0F172A))
                            .border(1.dp, if (!useSubdomain) Color(0xFF10B981) else Color(0xFF1E293B), RoundedCornerShape(6.dp))
                            .clickable { useSubdomain = false }
                            .padding(horizontal = 8.dp, vertical = 7.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = "No, Root Domain",
                                color = if (!useSubdomain) Color(0xFF34D399) else MaaSTextDim,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = activeZone.name,
                                color = if (!useSubdomain) Color(0xFFA7F3D0) else MaaSTextMuted,
                                fontSize = 9.sp
                            )
                        }
                    }
                }

                if (useSubdomain) {
                    Spacer(modifier = Modifier.height(6.dp))
                    OutlinedTextField(
                        value = subdomainInput,
                        onValueChange = { subdomainInput = it },
                        placeholder = { Text("Subdomain prefix (e.g. maas, api, app)", color = MaaSTextDim, fontSize = 11.sp) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(6.dp),
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Color(0xFF10B981),
                            unfocusedBorderColor = Color(0xFF1E293B),
                            focusedTextColor = MaaSWhite,
                            unfocusedTextColor = MaaSWhite
                        ),
                        textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                    )
                }

                Spacer(modifier = Modifier.height(6.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color(0xFF071B12).copy(alpha = 0.4f), RoundedCornerShape(4.dp))
                        .padding(horizontal = 8.dp, vertical = 5.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(imageVector = Icons.Default.Link, contentDescription = null, tint = Color(0xFF34D399), modifier = Modifier.size(13.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Live URL: https://$previewFullDomain",
                            color = Color(0xFF34D399),
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Text(text = "3. ROUTE TO LOCAL WORKLOAD / PORT", color = Color(0xFF94A3B8), fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                Spacer(modifier = Modifier.height(4.dp))
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(services) { s ->
                        val isSel = !isCustomPortSelected && selectedPort == s.port
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(if (isSel) MaaSEmerald else Color(0xFF202C3F))
                                .clickable {
                                    selectedPort = s.port
                                    isCustomPortSelected = false
                                }
                                .padding(horizontal = 7.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = ":${s.port} (${s.name})",
                                color = if (isSel) Color(0xFF000000) else MaaSTextDim,
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal
                            )
                        }
                    }
                    item {
                        val isSel = isCustomPortSelected
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(if (isSel) Color(0xFF143023) else Color(0xFF0E1724))
                                .border(1.dp, if (isSel) MaaSEmerald else Color(0xFF202C3F), RoundedCornerShape(4.dp))
                                .clickable { isCustomPortSelected = true }
                                .padding(horizontal = 7.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = "+ Custom Port",
                                color = if (isSel) MaaSEmerald else MaaSTextDim,
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal
                            )
                        }
                    }
                }

                if (isCustomPortSelected) {
                    Spacer(modifier = Modifier.height(6.dp))
                    OutlinedTextField(
                        value = customPortInput,
                        onValueChange = { customPortInput = it.filter { c -> c.isDigit() } },
                        placeholder = { Text("Port number e.g. 3000", color = MaaSTextDim, fontSize = 11.sp) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(6.dp),
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MaaSEmerald,
                            unfocusedBorderColor = Color(0xFF26354D),
                            focusedTextColor = MaaSWhite,
                            unfocusedTextColor = MaaSWhite
                        )
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                val executeDeployAction = {
                    isAutoDeploying = true
                    deployProgressText = "Connecting..."
                    viewModel.deployCustomDomainTunnel(
                        zone = activeZone,
                        subdomain = if (useSubdomain) cleanSub else "",
                        targetPort = effectivePort,
                        serviceName = targetServiceName,
                        onProgress = { step -> deployProgressText = step },
                        onComplete = { success, liveUrl, msg ->
                            isAutoDeploying = false
                            if (success && liveUrl != null) {
                                celebrationUrl = liveUrl
                            } else {
                                Toast.makeText(context, "Deploy error: $msg", Toast.LENGTH_LONG).show()
                            }
                        }
                    )
                }
                Button(
                    onClick = {
                        val existingMatch = managedDnsRecords.find { it.name.equals(previewFullDomain, ignoreCase = true) }
                        if (existingMatch != null) {
                            conflictingRecord = existingMatch
                            showConflictDialog = true
                        } else {
                            executeDeployAction()
                        }
                    },
                    enabled = !isAutoDeploying,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10B981), contentColor = Color(0xFF000000)),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    if (isAutoDeploying) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), color = Color(0xFF000000), strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Deploying: $deployProgressText",
                            color = Color(0xFF000000),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(imageVector = Icons.Default.CloudUpload, contentDescription = null, tint = Color(0xFF000000), modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Deploy to https://$previewFullDomain",
                                color = Color(0xFF000000),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }

                if (showConflictDialog) {
                    val existing = conflictingRecord
                    AlertDialog(
                        onDismissRequest = { showConflictDialog = false },
                        containerColor = Color(0xFF0F172A),
                        shape = RoundedCornerShape(12.dp),
                        title = {
                            Text(
                                text = "Domain Record Already Exists",
                                color = Color(0xFFF1F5F9),
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold
                            )
                        },
                        text = {
                            val routeInfo = if (existing?.serviceName != null) {
                                "(currently assigned to ${existing.serviceName} on port :${existing.targetPort ?: "unknown"})"
                            } else if (existing?.content != null) {
                                "(currently pointing to ${existing.content})"
                            } else {
                                ""
                            }
                            Text(
                                text = "A DNS record for '$previewFullDomain' already exists $routeInfo.\n\nDo you want to delete and replace the existing record to route to ${targetServiceName ?: "workload"} (Port :$effectivePort)?",
                                color = Color(0xFF94A3B8),
                                fontSize = 12.sp,
                                lineHeight = 18.sp
                            )
                        },
                        confirmButton = {
                            Button(
                                onClick = {
                                    showConflictDialog = false
                                    executeDeployAction()
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEF4444), contentColor = Color(0xFFFFFFFF)),
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Text("Replace & Delete Existing", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        },
                        dismissButton = {
                            Button(
                                onClick = { showConflictDialog = false },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1E293B), contentColor = Color(0xFF94A3B8)),
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Text("Cancel", fontSize = 11.sp)
                            }
                        }
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showAdvancedCredentials = !showAdvancedCredentials }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = if (showAdvancedCredentials) "Hide Advanced Credentials" else "Advanced: Manual Account ID & Tunnel Token",
                        color = MaaSTextDim,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                if (showAdvancedCredentials) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(text = "CLOUDFLARE ACCOUNT ID", color = MaaSTextDim, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                    Spacer(modifier = Modifier.height(2.dp))
                    OutlinedTextField(
                        value = cfAccountId,
                        onValueChange = { cfAccountId = it },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("Account ID", color = MaaSTextDim, fontSize = 10.sp) },
                        shape = RoundedCornerShape(6.dp),
                        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = MaaSWhite, unfocusedBorderColor = MaaSSurfaceBorder, focusedTextColor = MaaSWhite, unfocusedTextColor = MaaSWhite),
                        singleLine = true,
                        textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                    )

                    Spacer(modifier = Modifier.height(6.dp))
                    Text(text = "TUNNEL TOKEN (OPTIONAL OVERRIDE)", color = MaaSTextDim, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                    Spacer(modifier = Modifier.height(2.dp))
                    OutlinedTextField(
                        value = cfTunnelToken,
                        onValueChange = { cfTunnelToken = it },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("eyJh...", color = MaaSTextDim, fontSize = 10.sp) },
                        shape = RoundedCornerShape(6.dp),
                        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = MaaSWhite, unfocusedBorderColor = MaaSSurfaceBorder, focusedTextColor = MaaSWhite, unfocusedTextColor = MaaSWhite),
                        singleLine = true,
                        textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = {
                        val newConfig = CloudflareConfig(
                            mode = selectedMode,
                            apiToken = cfApiToken,
                            accountId = cfAccountId,
                            tunnelToken = cfTunnelToken,
                            customDomain = previewFullDomain,
                            verifiedAccountEmail = cfConfig.verifiedAccountEmail
                        )
                        viewModel.updateCloudflareConfig(newConfig)
                        Toast.makeText(context, "Configuration saved", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.weight(1f).height(36.dp),
                    shape = RoundedCornerShape(6.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1E1E1E), contentColor = MaaSWhite),
                    contentPadding = PaddingValues(horizontal = 8.dp)
                ) {
                    Text(text = "Save Config", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }

                val isTunnelActive = tunnelInfo.status == TunnelStatus.CONNECTED || tunnelInfo.status == TunnelStatus.CONNECTING
                Button(
                    onClick = {
                        if (isTunnelActive) {
                            viewModel.stopCloudflareTunnel()
                        } else {
                            val newConfig = CloudflareConfig(
                                mode = selectedMode,
                                apiToken = cfApiToken,
                                accountId = cfAccountId,
                                tunnelToken = cfTunnelToken,
                                customDomain = previewFullDomain,
                                verifiedAccountEmail = cfConfig.verifiedAccountEmail
                            )
                            viewModel.updateCloudflareConfig(newConfig)
                            viewModel.startCloudflareTunnel(targetPort = effectivePort, serviceName = targetServiceName)
                        }
                    },
                    modifier = Modifier.weight(1f).height(36.dp),
                    shape = RoundedCornerShape(6.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isTunnelActive) MaaSCrimson else MaaSWhite,
                        contentColor = if (isTunnelActive) MaaSWhite else Color(0xFF000000)
                    ),
                    contentPadding = PaddingValues(horizontal = 8.dp)
                ) {
                    Text(
                        text = if (isTunnelActive) "Stop Tunnel" else "Start Tunnel",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            if (tunnelInfo.publicUrl != null) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color(0xFF000000))
                        .border(1.dp, MaaSEmerald.copy(alpha = 0.3f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = tunnelInfo.publicUrl ?: "",
                        color = MaaSEmerald,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.weight(1f)
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Button(
                            onClick = {
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                clipboard.setPrimaryClip(ClipData.newPlainText("Tunnel URL", tunnelInfo.publicUrl))
                                Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
                            },
                            shape = RoundedCornerShape(4.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1F1F1F), contentColor = MaaSWhite),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Icon(imageVector = Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(12.dp))
                        }
                        Button(
                            onClick = {
                                if (tunnelInfo.status == TunnelStatus.CONNECTING) {
                                    Toast.makeText(context, "Waiting for Cloudflare DNS to propagate — do not restart tunnel", Toast.LENGTH_SHORT).show()
                                } else {
                                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(tunnelInfo.publicUrl))
                                    context.startActivity(intent)
                                }
                            },
                            shape = RoundedCornerShape(4.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1F1F1F), contentColor = MaaSWhite),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Icon(imageVector = Icons.Default.OpenInNew, contentDescription = null, modifier = Modifier.size(12.dp))
                        }
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = tunnelInfo.statusMessage,
                    color = MaaSTextDim,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
        }
    }

    celebrationUrl?.let { url ->
        DeploymentSuccessDialog(
            url = url,
            port = effectivePort,
            serviceName = targetServiceName,
            onDismiss = { celebrationUrl = null }
        )
    }
}

@Composable
private fun BackgroundHostingSection(
    viewModel: MaaSViewModel,
    keepAliveSettings: KeepAliveSettings,
    isInternetAvailable: Boolean,
    isBatteryOptimized: Boolean
) {
    val context = LocalContext.current

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(MaaSSurfaceCard)
            .border(1.dp, MaaSSurfaceBorder, RoundedCornerShape(10.dp))
            .padding(14.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(imageVector = Icons.Default.Security, contentDescription = null, tint = MaaSEmerald, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "24/7 Background Hosting",
                        color = MaaSWhite,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50.dp))
                        .background(if (isInternetAvailable) Color(0xFF132B1F) else Color(0xFF2B2111))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = if (isInternetAvailable) "Online" else "No Internet",
                        color = if (isInternetAvailable) MaaSEmerald else MaaSAmber,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = "Force 24-Hour Continuous Run", color = MaaSWhite, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = "Holds WakeLock, Wi-Fi Lock & auto-restarts daemon after reboot or OS idle.",
                        color = MaaSTextDim,
                        fontSize = 10.sp
                    )
                }
                Switch(
                    checked = keepAliveSettings.force24HourRun,
                    onCheckedChange = { viewModel.setForce24HourRun(it) },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.Black,
                        checkedTrackColor = MaaSEmerald
                    )
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = "Auto-Resume When Internet Connects", color = MaaSWhite, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = if (keepAliveSettings.desiredTunnelActive && keepAliveSettings.lastTunnelPort > 0) {
                            "Tracking :${keepAliveSettings.lastTunnelPort} (${keepAliveSettings.lastTunnelServiceName.ifBlank { "web" }}) • Resumes: ${keepAliveSettings.resumeCount}"
                        } else {
                            "Automatically reconnects website tunnels when Wi-Fi or data returns."
                        },
                        color = MaaSTextDim,
                        fontSize = 10.sp
                    )
                }
                Switch(
                    checked = keepAliveSettings.resumeOnInternet,
                    onCheckedChange = { viewModel.setResumeOnInternet(it) },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.Black,
                        checkedTrackColor = MaaSEmerald
                    )
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = "Auto-Protect on Project Start", color = MaaSWhite, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = "Automatically enables 24h mode whenever you deploy or expose a website.",
                        color = MaaSTextDim,
                        fontSize = 10.sp
                    )
                }
                Switch(
                    checked = keepAliveSettings.autoActivateOnProjectStart,
                    onCheckedChange = { viewModel.setAutoActivateOnProjectStart(it) },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.Black,
                        checkedTrackColor = MaaSEmerald
                    )
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = "Battery Optimization", color = MaaSWhite, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = if (isBatteryOptimized) "Whitelisted (unrestricted background execution)" else "Restricted (Android may suspend workloads after 5 min)",
                        color = MaaSTextDim,
                        fontSize = 10.sp
                    )
                }

                if (!isBatteryOptimized) {
                    Button(
                        onClick = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                                val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                                    data = Uri.parse("package:${context.packageName}")
                                }
                                context.startActivity(intent)
                            }
                        },
                        shape = RoundedCornerShape(4.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MaaSWhite, contentColor = Color(0xFF000000)),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text(text = "Exempt", fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            Button(
                onClick = {
                    viewModel.resumeHostedWorkloadsNow()
                    Toast.makeText(context, "Checking & resuming hosted workloads and tunnel...", Toast.LENGTH_SHORT).show()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(38.dp),
                shape = RoundedCornerShape(8.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF132B1F), contentColor = MaaSEmerald)
            ) {
                Icon(imageVector = Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(text = "Resume Services & Tunnel Now", fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun TelemetryDiagnosticsSection(
    logs: List<LogEntry>,
    viewModel: MaaSViewModel
) {
    val context = LocalContext.current

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(MaaSSurfaceCard)
            .border(1.dp, MaaSSurfaceBorder, RoundedCornerShape(10.dp))
            .padding(14.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(imageVector = Icons.Default.Description, contentDescription = null, tint = MaaSWhite, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Telemetry & Diagnostics Logs",
                        color = MaaSWhite,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color(0xFF1E1E1E))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = "${logs.size} EVENTS",
                        color = MaaSTextDim,
                        fontSize = 9.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Text(
                text = "Download complete operational logs, Linux rootfs diagnostics, and Cloudflare tunnel events to inspect errors or monitor server state.",
                color = MaaSTextMuted,
                fontSize = 11.sp
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = {
                        val (file, reportText) = viewModel.exportLogs(context)
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(ClipData.newPlainText("MaaS Logs", reportText))
                        val targetPath = file?.name ?: "storage"
                        Toast.makeText(context, "Logs saved to Downloads ($targetPath) & copied to clipboard!", Toast.LENGTH_LONG).show()
                    },
                    modifier = Modifier.weight(1f).height(38.dp),
                    shape = RoundedCornerShape(6.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MaaSWhite, contentColor = Color(0xFF000000)),
                    contentPadding = PaddingValues(horizontal = 8.dp)
                ) {
                    Icon(imageVector = Icons.Default.Download, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(text = "Download Logs", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }

                Button(
                    onClick = {
                        val (_, reportText) = viewModel.exportLogs(context)
                        val sendIntent = Intent().apply {
                            action = Intent.ACTION_SEND
                            putExtra(Intent.EXTRA_TEXT, reportText)
                            putExtra(Intent.EXTRA_SUBJECT, "MaaS Node Diagnostics")
                            type = "text/plain"
                        }
                        context.startActivity(Intent.createChooser(sendIntent, "Export MaaS Logs"))
                    },
                    modifier = Modifier.weight(1f).height(38.dp),
                    shape = RoundedCornerShape(6.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1E1E1E), contentColor = MaaSWhite),
                    contentPadding = PaddingValues(horizontal = 8.dp)
                ) {
                    Icon(imageVector = Icons.Default.Share, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(text = "Share Logs", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }

            if (logs.isNotEmpty()) {
                Text(
                    text = "RECENT LOG ACTIVITY",
                    color = MaaSTextDim,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.5.sp
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color(0xFF000000))
                        .border(1.dp, Color(0xFF1C1C1C), RoundedCornerShape(6.dp))
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    logs.takeLast(4).reversed().forEach { log ->
                        Text(
                            text = "[${log.level.name}] ${log.message}",
                            color = when (log.level.name) {
                                "ERROR" -> Color(0xFFEF4444)
                                "SUCCESS" -> MaaSEmerald
                                "WARN" -> Color(0xFFF59E0B)
                                else -> MaaSTextMuted
                            },
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingDetailRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            color = MaaSTextDim,
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.padding(end = 12.dp)
        )
        Text(
            text = value,
            color = MaaSWhite,
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f, fill = false)
        )
    }
}
        
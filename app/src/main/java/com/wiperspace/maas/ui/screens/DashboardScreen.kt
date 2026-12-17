package com.wiperspace.maas.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BatteryFull
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeveloperBoard
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wiperspace.maas.R
import com.wiperspace.maas.engine.TunnelStatus
import com.wiperspace.maas.model.ServiceItem
import com.wiperspace.maas.ui.theme.MaaSBackground
import com.wiperspace.maas.ui.theme.MaaSBlue
import com.wiperspace.maas.ui.theme.MaaSGreen
import com.wiperspace.maas.ui.theme.MaaSPurple
import com.wiperspace.maas.ui.theme.MaaSSurface
import com.wiperspace.maas.ui.theme.MaaSSurfaceBorder
import com.wiperspace.maas.ui.theme.MaaSTextDim
import com.wiperspace.maas.ui.theme.MaaSTextMuted
import com.wiperspace.maas.ui.theme.MaaSWhite
import com.wiperspace.maas.viewmodel.MaaSViewModel
import java.util.Locale

/**
 * Android Vector Head Icon matching mockup.
 */
@Composable
fun AndroidHeadIcon(modifier: Modifier = Modifier, tint: Color = MaaSGreen) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height

        val domePath = Path().apply {
            moveTo(w * 0.15f, h * 0.85f)
            cubicTo(w * 0.15f, h * 0.35f, w * 0.85f, h * 0.35f, w * 0.85f, h * 0.85f)
            close()
        }
        drawPath(domePath, color = tint)

        drawCircle(
            color = Color(0xFF090D12),
            radius = w * 0.065f,
            center = Offset(w * 0.38f, h * 0.60f)
        )
        drawCircle(
            color = Color(0xFF090D12),
            radius = w * 0.065f,
            center = Offset(w * 0.62f, h * 0.60f)
        )

        drawLine(
            color = tint,
            start = Offset(w * 0.32f, h * 0.40f),
            end = Offset(w * 0.22f, h * 0.18f),
            strokeWidth = 2.2.dp.toPx(),
            cap = StrokeCap.Round
        )
        drawLine(
            color = tint,
            start = Offset(w * 0.68f, h * 0.40f),
            end = Offset(w * 0.78f, h * 0.18f),
            strokeWidth = 2.2.dp.toPx(),
            cap = StrokeCap.Round
        )
    }
}

/**
 * Dynamic System-Load-Reactive Green Waveform line drawn on Cloud Node Card.
 */
@Composable
fun CloudNodeWaveform(
    modifier: Modifier = Modifier,
    cpuPercent: Int = 18
) {
    val clampedCpu = cpuPercent.coerceIn(5, 100)
    val loadRatio = clampedCpu / 100f

    val cycleDuration = (2600 - (loadRatio * 1800)).toInt().coerceIn(700, 2600)

    val infiniteTransition = rememberInfiniteTransition(label = "ecg_load_pulse")
    val phase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = cycleDuration, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "phase"
    )

    val path = remember { Path() }
    val fillPath = remember { Path() }
    val gradientColors = remember(loadRatio) {
        listOf(
            Color(0xFF22C55E).copy(alpha = 0.18f + (loadRatio * 0.20f)),
            Color.Transparent
        )
    }
    val strokeColor = if (clampedCpu > 80) Color(0xFF4ADE80) else Color(0xFF22C55E)

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas
        path.reset()
        fillPath.reset()

        val baseY = h * 0.65f
        val maxSpikeHeight = (h * 0.45f) * (0.6f + loadRatio * 0.6f)

        val steps = 48
        val dx = w / steps

        path.moveTo(0f, baseY)

        for (i in 0..steps) {
            val x = i * dx
            val normX = x / w

            val pulseCenter = phase
            val dist = kotlin.math.abs(normX - pulseCenter)
            val wrappedDist = minOf(dist, 1f - dist)

            val yOffset = if (wrappedDist < 0.12f) {
                val rel = (wrappedDist / 0.12f) * Math.PI.toFloat()
                val cardiacSpike = (kotlin.math.sin(rel * 2.0).toFloat()) * maxSpikeHeight
                cardiacSpike
            } else {
                (kotlin.math.sin((normX * 8f + phase * 6.28f).toDouble()).toFloat()) * (h * 0.04f * (0.5f + loadRatio * 0.5f))
            }

            val y = (baseY - yOffset).coerceIn(4f, h - 2f)
            path.lineTo(x, y)
        }

        fillPath.addPath(path)
        fillPath.lineTo(w, h)
        fillPath.lineTo(0f, h)
        fillPath.close()

        drawPath(
            path = fillPath,
            brush = Brush.verticalGradient(
                colors = gradientColors,
                startY = 0f,
                endY = h
            )
        )

        drawPath(
            path = path,
            color = strokeColor,
            style = Stroke(
                width = (2.2f + loadRatio * 0.8f).dp.toPx(),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round
            )
        )
    }
}

/**
 * Single Hardware Metric Card matching 2x2 grid in mockup.
 */
@Composable
fun DashboardMetricCard(
    modifier: Modifier = Modifier,
    icon: ImageVector,
    title: String,
    value: String,
    progress: Float,
    barColor: Color
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(MaaSSurface)
            .border(1.dp, MaaSSurfaceBorder, RoundedCornerShape(16.dp))
            .padding(14.dp)
    ) {
        Column {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaaSTextMuted,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = title,
                    color = MaaSTextMuted,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = value,
                color = MaaSWhite,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Default,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(modifier = Modifier.height(10.dp))

            LinearProgressIndicator(
                progress = { progress.coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp)),
                color = barColor,
                trackColor = Color(0xFF1E2633),
                strokeCap = StrokeCap.Round
            )
        }
    }
}

@Composable
fun DashboardScreen(
    viewModel: MaaSViewModel,
    onNavigateDeploy: () -> Unit,
    onNavigateServices: () -> Unit,
    onNavigateDatabases: () -> Unit,
    onNavigateEC2: () -> Unit = {}
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("maas_user_prefs", Context.MODE_PRIVATE) }
    var userName by remember { mutableStateOf(prefs.getString("user_name", "") ?: "") }
    var showNameDialog by remember { mutableStateOf(userName.isBlank()) }
    var tempNameInput by remember { mutableStateOf(userName) }

    val metrics by viewModel.metrics.collectAsState()
    val isDaemonRunning by viewModel.isDaemonRunning.collectAsState()
    val services by viewModel.services.collectAsState()
    val tunnelInfo by viewModel.tunnelInfo.collectAsState()
    val containerProcesses by viewModel.containerProcesses.collectAsState()

    var showProcessSection by remember { mutableStateOf(false) }

    if (showNameDialog) {
        AlertDialog(
            onDismissRequest = {
                if (userName.isNotBlank()) showNameDialog = false
            },
            containerColor = Color(0xFF11161D),
            shape = RoundedCornerShape(18.dp),
            title = {
                Text(
                    text = if (userName.isBlank()) "Welcome to MaaS" else "Personalize Cloud Node",
                    color = MaaSWhite,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp
                )
            },
            text = {
                Column {
                    Text(
                        text = "Enter your name to personalize your cloud node dashboard:",
                        color = MaaSTextDim,
                        fontSize = 13.sp
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    OutlinedTextField(
                        value = tempNameInput,
                        onValueChange = { tempNameInput = it },
                        placeholder = { Text("Enter your name...", color = MaaSTextDim) },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MaaSGreen,
                            unfocusedBorderColor = Color(0xFF1F2937),
                            focusedTextColor = MaaSWhite,
                            unfocusedTextColor = MaaSWhite
                        ),
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val trimmed = tempNameInput.trim()
                        val finalName = if (trimmed.isNotBlank()) trimmed else "Cloud Engineer"
                        userName = finalName
                        prefs.edit().putString("user_name", finalName).apply()
                        showNameDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaaSGreen, contentColor = Color.Black),
                    shape = RoundedCornerShape(50.dp)
                ) {
                    Text("Continue", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                if (userName.isNotBlank()) {
                    TextButton(onClick = { showNameDialog = false }) {
                        Text("Cancel", color = MaaSTextDim)
                    }
                }
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaaSBackground)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        // --- 1. Top Greeting Header ---
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable {
                    tempNameInput = userName
                    showNameDialog = true
                }
        ) {
            Text(
                text = "Hi, ${userName.ifBlank { "Cloud Engineer" }}",
                color = MaaSWhite,
                fontSize = 28.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.width(8.dp))
            Icon(
                imageVector = Icons.Default.Edit,
                contentDescription = "Edit Name",
                tint = MaaSTextDim,
                modifier = Modifier.size(16.dp)
            )
        }

        Spacer(modifier = Modifier.height(4.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(14.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(MaaSGreen)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "Your MaaS cloud node is running.",
                color = MaaSTextMuted,
                fontSize = 13.sp,
                fontWeight = FontWeight.Normal
            )
        }

        Spacer(modifier = Modifier.height(18.dp))

        // --- 2. Cloud Node Card with Waveform ---
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(MaaSSurface)
                .border(1.dp, MaaSSurfaceBorder, RoundedCornerShape(18.dp))
        ) {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Image(
                            painter = painterResource(id = R.drawable.ic_cellix_mark),
                            contentDescription = "MaaS Logo",
                            modifier = Modifier.size(34.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = "Cloud Node",
                                color = MaaSWhite,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "MaaS-Node-01",
                                color = MaaSTextDim,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Normal
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50.dp))
                            .background(Color(0xFF132B1F))
                            .border(1.dp, Color(0xFF1E5034), RoundedCornerShape(50.dp))
                            .padding(horizontal = 12.dp, vertical = 5.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(if (isDaemonRunning) MaaSGreen else MaaSTextDim)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (isDaemonRunning) "Running" else "Standby",
                                color = if (isDaemonRunning) MaaSGreen else MaaSTextDim,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }

                CloudNodeWaveform(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(34.dp),
                    cpuPercent = metrics.cpuLoadPercent
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // --- 3. 2x2 Hardware Telemetry Cards Grid ---
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            DashboardMetricCard(
                modifier = Modifier.weight(1f),
                icon = Icons.Default.DeveloperBoard,
                title = "CPU",
                value = "${metrics.cpuLoadPercent}%",
                progress = metrics.cpuLoadPercent / 100f,
                barColor = MaaSGreen
            )

            DashboardMetricCard(
                modifier = Modifier.weight(1f),
                icon = Icons.Default.Memory,
                title = "RAM",
                value = String.format(Locale.US, "%.1f / %.1f GB", metrics.ramUsedGb, metrics.ramTotalGb),
                progress = metrics.ramPercent / 100f,
                barColor = MaaSBlue
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            DashboardMetricCard(
                modifier = Modifier.weight(1f),
                icon = Icons.Default.Storage,
                title = "Storage",
                value = String.format(Locale.US, "%.1f / %.0f GB", metrics.storageUsedGb, metrics.storageTotalGb),
                progress = metrics.storagePercent / 100f,
                barColor = MaaSPurple
            )

            DashboardMetricCard(
                modifier = Modifier.weight(1f),
                icon = Icons.Default.BatteryFull,
                title = "Battery",
                value = "${metrics.batteryPercent}%",
                progress = metrics.batteryPercent / 100f,
                barColor = MaaSGreen
            )
        }

        Spacer(modifier = Modifier.height(14.dp))

        // --- 4. Public Access Card ---
        val isTunnelActive = tunnelInfo.status == TunnelStatus.CONNECTED && !tunnelInfo.publicUrl.isNullOrBlank()

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(MaaSSurface)
                .border(1.dp, MaaSSurfaceBorder, RoundedCornerShape(16.dp))
                .clickable {
                    if (isTunnelActive) {
                        try {
                            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(tunnelInfo.publicUrl))
                            context.startActivity(intent)
                        } catch (_: Exception) {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            clipboard.setPrimaryClip(ClipData.newPlainText("Tunnel URL", tunnelInfo.publicUrl))
                            Toast.makeText(context, "Copied tunnel URL", Toast.LENGTH_SHORT).show()
                        }
                    } else {
                        onNavigateServices()
                    }
                }
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.Public,
                        contentDescription = null,
                        tint = MaaSWhite,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(modifier = Modifier.width(14.dp))
                    Column {
                        Text(
                            text = "Public Access",
                            color = MaaSWhite,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = if (isTunnelActive) (tunnelInfo.publicUrl ?: "Cloudflare Tunnel") else "Cloudflare Tunnel",
                            color = if (isTunnelActive) MaaSGreen else MaaSTextDim,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Icon(
                    imageVector = Icons.Default.OpenInNew,
                    contentDescription = "Open",
                    tint = MaaSTextDim,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(18.dp))

        // --- 5. Running Services Section Header ---
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Layers,
                    contentDescription = null,
                    tint = MaaSWhite,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Running Services",
                    color = MaaSWhite,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            Text(
                text = "View All →",
                color = MaaSGreen,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .clickable { onNavigateServices() }
                    .padding(4.dp)
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Running Services Card Container
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(MaaSSurface)
                .border(1.dp, MaaSSurfaceBorder, RoundedCornerShape(16.dp))
                .padding(vertical = 4.dp, horizontal = 14.dp)
        ) {
            if (services.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 20.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "No active workloads running",
                        color = MaaSTextDim,
                        fontSize = 13.sp
                    )
                }
            } else {
                Column {
                    services.take(4).forEachIndexed { index, service ->
                        RunningServiceRow(
                            service = service,
                            onManage = { onNavigateServices() },
                            onRestart = { viewModel.restartService(service.id) },
                            onStop = { viewModel.stopService(service.id) },
                            onDelete = { viewModel.deleteService(service.id) },
                            onUpdate = { name, desc, port, domain ->
                                viewModel.updateService(service.id, name, desc, port, domain)
                            },
                            onStartQuickTunnel = {
                                viewModel.startQuickTunnelForPort(service.port, service.name)
                                Toast.makeText(context, "Starting Quick Tunnel for :${service.port}...", Toast.LENGTH_SHORT).show()
                            },
                            onConfigureDomain = { onNavigateServices() }
                        )
                        if (index < services.take(4).size - 1) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(1.dp)
                                    .background(Color(0xFF161E29))
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(20.dp))

        // --- 6. Primary Action: + Deploy New Service Pill Button ---
        Button(
            onClick = onNavigateDeploy,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
            shape = RoundedCornerShape(50.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaaSGreen,
                contentColor = Color(0xFF000000)
            )
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Deploy New Service",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // --- Diagnostic Process Inspector (Collapsible at bottom) ---
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(Color(0xFF0C1016))
                .border(1.dp, Color(0xFF1A222F), RoundedCornerShape(8.dp))
                .clickable { showProcessSection = !showProcessSection }
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(if (containerProcesses.isNotEmpty()) MaaSGreen else MaaSTextDim)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Container Processes (${containerProcesses.size})",
                    color = MaaSTextMuted,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    fontFamily = FontFamily.Monospace
                )
            }
            Text(
                text = if (showProcessSection) "Hide" else "Inspect",
                color = MaaSTextDim,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold
            )
        }

        AnimatedVisibility(visible = showProcessSection) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                containerProcesses.forEach { proc ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(0xFF0D1219))
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = proc.name,
                                    color = MaaSWhite,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "PID ${proc.pid}",
                                    color = MaaSTextDim,
                                    fontSize = 10.sp,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                            Text(
                                text = proc.command,
                                color = MaaSTextDim,
                                fontSize = 10.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        if (proc.isKillable) {
                            Text(
                                text = "Kill",
                                color = Color(0xFFEF4444),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .clickable {
                                        viewModel.killProcess(proc.pid) { success ->
                                            Toast.makeText(
                                                context,
                                                if (success) "Killed PID ${proc.pid}" else "Failed",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    }
                                    .padding(4.dp)
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(20.dp))
    }
}

@Composable
private fun RunningServiceRow(
    service: ServiceItem,
    onManage: () -> Unit,
    onRestart: () -> Unit,
    onStop: () -> Unit,
    onDelete: () -> Unit = {},
    onUpdate: ((name: String, desc: String, port: Int, domain: String?) -> Unit)? = null,
    onStartQuickTunnel: () -> Unit = {},
    onConfigureDomain: () -> Unit = {}
) {
    var menuExpanded by remember { mutableStateOf(false) }
    var showEditDialog by remember { mutableStateOf(false) }

    var editName by remember(service.name) { mutableStateOf(service.name) }
    var editDescription by remember(service.description) { mutableStateOf(service.description) }
    var editPort by remember(service.port) { mutableStateOf(service.port.toString()) }
    var editDomain by remember(service.domain) { mutableStateOf(service.domain ?: "") }

    val editFieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = MaaSGreen,
        unfocusedBorderColor = Color(0xFF263345),
        focusedTextColor = MaaSWhite,
        unfocusedTextColor = MaaSWhite
    )

    if (showEditDialog) {
        AlertDialog(
            onDismissRequest = { showEditDialog = false },
            title = {
                Text(
                    text = "Modify Workload",
                    color = MaaSWhite,
                    fontWeight = FontWeight.Bold,
                    fontSize = 17.sp
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = editName,
                        onValueChange = { editName = it },
                        label = { Text("Service Name", color = MaaSTextDim) },
                        singleLine = true,
                        colors = editFieldColors,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = editDescription,
                        onValueChange = { editDescription = it },
                        label = { Text("Task / Command / Description", color = MaaSTextDim) },
                        singleLine = true,
                        colors = editFieldColors,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = editPort,
                        onValueChange = { editPort = it },
                        label = { Text("Port (e.g. 8000)", color = MaaSTextDim) },
                        singleLine = true,
                        colors = editFieldColors,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = editDomain,
                        onValueChange = { editDomain = it },
                        label = { Text("Domain / Subdomain", color = MaaSTextDim) },
                        singleLine = true,
                        colors = editFieldColors,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val parsedPort = editPort.trim().toIntOrNull() ?: service.port
                        onUpdate?.invoke(
                            editName.trim().ifBlank { service.name },
                            editDescription.trim(),
                            parsedPort,
                            editDomain.trim().ifBlank { null }
                        )
                        showEditDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaaSGreen, contentColor = Color.Black),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text("Save Changes", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showEditDialog = false }) {
                    Text("Cancel", color = MaaSTextDim)
                }
            },
            containerColor = Color(0xFF11161D),
            shape = RoundedCornerShape(16.dp)
        )
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onManage() }
            .padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(if (service.status.name == "ONLINE") MaaSGreen else MaaSTextDim)
            )

            Spacer(modifier = Modifier.width(12.dp))

            Column {
                Text(
                    text = service.name,
                    color = MaaSWhite,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = service.type.displayName,
                    color = MaaSTextDim,
                    fontSize = 12.sp
                )
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = ":${service.port}",
                color = MaaSTextMuted,
                fontSize = 13.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Medium
            )

            Spacer(modifier = Modifier.width(6.dp))

            Box {
                Icon(
                    imageVector = Icons.Default.MoreVert,
                    contentDescription = "Options",
                    tint = MaaSTextDim,
                    modifier = Modifier
                        .size(20.dp)
                        .clip(CircleShape)
                        .clickable { menuExpanded = true }
                )

                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                    modifier = Modifier
                        .background(Color(0xFF141923))
                        .border(1.dp, Color(0xFF232D3F))
                ) {
                    DropdownMenuItem(
                        text = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Quick Tunnel", color = Color(0xFF22C55E), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        },
                        onClick = {
                            menuExpanded = false
                            onStartQuickTunnel()
                        }
                    )
                    DropdownMenuItem(
                        text = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Custom Domain", color = Color(0xFF38BDF8), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        },
                        onClick = {
                            menuExpanded = false
                            onConfigureDomain()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Restart Service", color = MaaSWhite, fontSize = 12.sp) },
                        onClick = {
                            menuExpanded = false
                            onRestart()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Stop Service", color = Color(0xFFEF4444), fontSize = 12.sp) },
                        onClick = {
                            menuExpanded = false
                            onStop()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Manage Workload", color = MaaSGreen, fontSize = 12.sp) },
                        onClick = {
                            menuExpanded = false
                            onManage()
                        }
                    )
                    DropdownMenuItem(
                        text = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.Edit,
                                    contentDescription = null,
                                    tint = MaaSGreen,
                                    modifier = Modifier.size(13.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Modify Workload", color = MaaSGreen, fontSize = 12.sp)
                            }
                        },
                        onClick = {
                            menuExpanded = false
                            showEditDialog = true
                        }
                    )
                    DropdownMenuItem(
                        text = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.Delete,
                                    contentDescription = null,
                                    tint = Color(0xFFEF4444),
                                    modifier = Modifier.size(13.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Delete Workload", color = Color(0xFFEF4444), fontSize = 12.sp)
                            }
                        },
                        onClick = {
                            menuExpanded = false
                            onDelete()
                        }
                    )
                }
            }
        }
    }
}

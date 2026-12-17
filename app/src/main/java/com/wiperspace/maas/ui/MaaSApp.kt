package com.wiperspace.maas.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wiperspace.maas.ui.screens.DashboardScreen
import com.wiperspace.maas.ui.screens.DeployWizardScreen
import com.wiperspace.maas.ui.screens.EC2TerminalScreen
import com.wiperspace.maas.ui.screens.ServicesScreen
import com.wiperspace.maas.ui.screens.SettingsScreen
import com.wiperspace.maas.ui.theme.MaaSBackground
import com.wiperspace.maas.ui.theme.MaaSGreen
import com.wiperspace.maas.ui.theme.MaaSSurface
import com.wiperspace.maas.ui.theme.MaaSSurfaceBorder
import com.wiperspace.maas.ui.theme.MaaSTextDim
import com.wiperspace.maas.ui.theme.MaaSGreen
import com.wiperspace.maas.ui.theme.MaaSTextMuted
import com.wiperspace.maas.ui.theme.MaaSWhite
import com.wiperspace.maas.viewmodel.MaaSViewModel

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.ViewModel
import com.wiperspace.maas.R

data class NavTab(val title: String, val icon: ImageVector)

@Composable
fun CellixLogo(modifier: Modifier = Modifier) {
    Image(
        painter = painterResource(id = R.drawable.ic_cellix_mark),
        contentDescription = "Cellix Cloud Logo",
        modifier = modifier
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MaaSApp(viewModel: MaaSViewModel) {
    var currentTab by rememberSaveable {mutableIntStateOf(0) }
    val isDaemonRunning by viewModel.isDaemonRunning.collectAsState()
    val tunnelInfo by viewModel.tunnelInfo.collectAsState()
    val services by viewModel.services.collectAsState()
    var showNotificationDialog by rememberSaveable{mutableIntStateOf(false)}

    val navTabs = listOf(
        NavTab("Home", Icons.Default.Home),
        NavTab("Services", Icons.Default.Layers),
        NavTab("Terminal", Icons.Default.Settings)
    )

    BackHandler(enabled = currentTab != 0) {
        currentTab = 0
    }

    if(showNotificationDialog) {
        CellixNotificationDialog(
            isDaemonRunning = isDaemonRunning,
            tunnelUrl = tunnelInfo.publicUrl,
            servicesCount = services.size,
            runningCount = services.count{it.status.name == "ONLINE"},
            onDismiss = {showNotificationDialog = false},
            onOpenTerminal = {
                currentTab = 2
                showNotificationDialog = false
            },
            onOpenSettings = {
                currentTab =3
                showNotificationDialog = false
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 4.dp, end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ){
                        CellixLogo(modifier = Modifier.width(30.dp))

                        Spacer(modifier = Modifier.width(10.dp))

                        Column(verticalArrangement = Arrangement.Center) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = "Cellix",
                                    color = MaaSWhite,
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "Cloud",
                                    color = MaaSGreen,
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Text(
                                text = "CELLULAR CLOUD AS A SERVICE",
                                color = MaaSTextMuted,
                                fontSize = 8.sp,
                                letterSpacing = 0.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        Spacer(modifier = Modifier.weight(1f))

                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .clickable{showNotificationDialog = true}
                                .padding(8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Notifications,
                                contentDescription = "Notifications",
                                tint = MaaSWhite,
                                modifier = Modifier.size(20.dp)
                            )
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .align(Alignment.TopEnd)
                                    .clip(CircleShape)
                                    .background(if(isDaemonRunning) MaaSGreen else Color(0xFFEF4444))
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaaSBackground,
                    titleContentColor = MaaSWhite
                )
            )
        },
        buttonBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaaSBackground)
                    .navigationBarsPadding()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(Color(0xFF182330), RoundedCornerShape(24.dp))
                        .padding(vertical = 4.dp, horizontal = 6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceAround,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        navTabs.forEachIndexed { index, tab ->
                            val isSelected = currentTab == index
                            val itemBg = if (isSelected) Color(0xFF132B1F) else Color.Transparent
                            val itemTint = if(isSelected) MaaSGreen else MaaSTextDim

                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(itemBg)
                                    .clickable{currentTab = index}
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.Center
                                ) {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.Center
                                    ) {
                                        Icon(
                                            imageVector = tab.icon,
                                            contentDescription = tab.title,
                                            tint = itemTint,
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Spacer(modifier = Modifier.height(3.dp))
                                        Text(
                                            text = tab.title,
                                            color = itemTint,
                                            fontSize = 10.sp,
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            },
            containterColor = MaaSBackground
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            val isTerminalActive = currentTab == 2
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        alpha = if (isTerminalActive) 1f else 0f
                        translationX = if (isTerminalActive) 0f else 50000f
                    }
            ) {
                EC2TerminalScreen(viewModel = viewModel)
            }

            when(currentTab) {
                0 -> DashboardScreen(
                    viewModel = viewModel,
                    onNavigateDeploy = {currentTab = 4},
                    onNavigateServices = {currentTab = 1},
                    onNavigateDatabases = {currentTab = 1},
                    onNavigateEC2 = {currentTab = 2}
                )
                1 -> ServicesScreen(
                    viewModel = viewModel,
                    onNavigateDeploy = {currentTab = 4}
                )
                2-> {
                    //rendered
                }
                3 -> SettingsScreen(viewModel = viewModel)
                4 -> DeployWizardScreen(
                    viewModel = viewModel,
                    onDeploymentFinished = {currentTab = 1},
                    onCancel = {currentTab = 1}
                )
            }
        }
        }
}
        @Composable
        fun CellixNotificationDialog(
            isDaemonRunning: Boolean,
            tunnelUrl: String?,
            servicesCount: Int,
            runningCount: Int,
            onDismiss: () -> Unit,
            onOpenTerminal: () -> Unit,
            onOpenSetting: () -> Unit
        ) {
        AlertDialog(
            onDismissRequest = onDismiss,
            confirmButton = {
                TextButton(onClick = onDismiss) {
                    Text("Dismiss", color = MaaSGreen, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = onOpenTerminal) {
                    Text("Open Terminal", color = MaaSTextDim)
                }
            },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Notifications,
                        contentDescription = null,
                        tint = MaaSGreen,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Node Notifications",
                        color = MaaSWhite,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    NotificationItemCard (
                        title = if (isDaemonRunning) "Cloud Daemon Active" else "Cloud Daemon Standby",
                        description = if (isDaemonRunning) "Cellix background process runer & monitor are active." else "Tap toogle in settings to enable 24/7 background mode.",
                        isSuccess = isDaemonRunning
                    )

                    NotificationItemCard(
                        title = "Workload Monitor",
                        description = "$runningCount of $servicesCount workloads currently active and serving requests",
                        isSuccess = runningCount > 0
                    )

                    NotificationItemCard(
                        title = "Cloudflare Edge Tunnel",
                        description = if (!tunnelUrl.isNullOrBlank()) "Public domain active $tunnelUrl" else "No public edge tunnel active. Expose workloads via Services tab.",
                        isSuccess = !tunnelUrl.isNullOrBlank()
                    )
                }
            },
            containerColor = Color(0xFF11161D),
            textContentColor = MaaSTextDim,
            shape = RoundedCornerShape(18.dp)
        )
}

@Composable
private fun NotificationItemCard(
    title: String,
    description: Sting,
    isSuceess: Boolean
) {
Box(
    modifier = Modifier
        .fillMaxWidth()
        .clip(RoundedCornerShape(10.dp))
        .background(Color(0xFF0A0E14))
        .border(1.dp, Color(0xFF1B2330), RoundedCornerShape(10.dp))
) {
    Row(verticalAlignment = Alignment.Top) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .padding(top = 4.dp)
                .clip(CircleShape)
                .background(if (isSuceess) MaaSGreen else Color(0xFFAB308))
        )
        Spacer(modifier = Modifier.width(10.dp))
        Column {
            Text(
                text = title,
                color = MaaSWhite,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = description,
                color = MaaSTextDim,
                fontSize = 11.sp,
                lineHeight = 15.sp
            )
        }
    }
    }
}

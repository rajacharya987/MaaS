package com.wiperspace.maas.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wiperspace.maas.engine.CloudflareDnsRecord
import com.wiperspace.maas.engine.CloudflareZone
import com.wiperspace.maas.engine.TunnelInfo
import com.wiperspace.maas.engine.TunnelStatus
import com.wiperspace.maas.model.ServiceItem
import com.wiperspace.maas.model.ServiceType
import com.wiperspace.maas.ui.components.DeploymentSuccessDialog
import com.wiperspace.maas.ui.components.ServiceCard
import com.wiperspace.maas.ui.theme.MaaSEmerald
import com.wiperspace.maas.ui.theme.MaaSGreen
import com.wiperspace.maas.ui.theme.MaaSSurface
import com.wiperspace.maas.ui.theme.MaaSSurfaceBorder
import com.wiperspace.maas.ui.theme.MaaSSurfaceCard
import com.wiperspace.maas.ui.theme.MaaSTextDim
import com.wiperspace.maas.ui.theme.MaaSTextMuted
import com.wiperspace.maas.ui.theme.MaaSWhite
import com.wiperspace.maas.viewmodel.MaaSViewModel
import java.io.File

@Composable
fun ServicesScreen(
    viewModel: MaaSViewModel,
    onNavigateDeploy: () -> Unit
) {
    val context = LocalContext.current
    val services by viewModel.services.collectAsState()
    val tunnelInfo by viewModel.tunnelInfo.collectAsState()
    var sectionIndex by remember { mutableIntStateOf(0) } // 0: Workloads, 1: Domains, 2: Databases
    var searchQuery by remember { mutableStateOf("") }
    var activeFileServices by remember { mutableStateOf<ServiceItem?>(null) }
    var serviceFileKey by remember { mutableIntStateOf(0) }
    var serviceForCustomDomain by remember { mutableStateOf<ServiceItem?>(null) }
    var celebrationUrl by remember { mutableStateOf<String?>(null) }
    var celebrationPort by remember { mutableIntStateOf(3000) }
    var celebrationServiceName by remember { mutableStateOf<String?>(null) }
    var syncedSelectedPort by remember { mutableIntStateOf(3000) }

    val zipLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val s = activeFileServices
        if (uri != null && s != null) {
            val dir = File(s.directoryPath)
            val count = viewModel.extractZipToFolder(uri, dir, context)
            if (count > 0) {
                Toast.makeText(
                    context,
                    "Unpacked $count files into Termux: ~/sites/${s.name}/",
                    Toast.LENGTH_SHORT
                ).show()
                serviceFileKey++
            } else {
                Toast.makeText(context, "Could not extract ZIP", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val fileLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val s = activeFileServices
        if (uri != null && s != null) {
            val dir = File(s.directoryPath)
            val fname = viewModel.copyFileToFolder(uri, dir, context)
            if (fname != null) {
                Toast.makeText(context, "Uploaded $fname into Termux: ~/sites/${s.name}/", Toast.LENGTH_SHORT).show()
                serviceFileKey++
            }
        }
    }

    val filteredServices = services.filter { s ->
        s.name.contains(searchQuery, ignoreCase = true) ||
                s.port.toString().contains(searchQuery) ||
                (s.domain ?: "").contains(searchQuery, ignoreCase = true)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(com.wiperspace.maas.ui.theme.MaaSBackground)
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Text(
            text = "Services",
            color = MaaSWhite,
            fontSize = 28.sp,
            fontWeight = FontWeight.Bold
        )

        Spacer(modifier = Modifier.height(4.dp))

        Text(
            text = "Manage your running workloads.",
            color = MaaSTextMuted,
            fontSize = 14.sp
        )

        Spacer(modifier = Modifier.height(16.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            val sections = listOf("Workloads", "Domains", "Databases")
            sections.forEachIndexed { index, title ->
                val isSelected = sectionIndex == index
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50.dp))
                        .background(if (isSelected) com.wiperspace.maas.ui.theme.MaaSGreen else Color.Transparent)
                        .border(
                            1.dp,
                            if (isSelected) com.wiperspace.maas.ui.theme.MaaSGreen else MaaSSurfaceBorder,
                            RoundedCornerShape(50.dp)
                        )
                        .clickable { sectionIndex = index }
                        .padding(horizontal = 20.dp, vertical = 9.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = title,
                        color = if (isSelected) Color(0xFF000000) else MaaSWhite,
                        fontSize = 13.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        if (sectionIndex == 2) {
            DatabaseExplorerScreen(viewModel = viewModel)
        } else if (sectionIndex == 1) {
            DomainsAndRoutingView(viewModel = viewModel, initialPort = syncedSelectedPort)
        } else {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = {searchQuery = it},
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp),
                placeholder = {
                    Text("Search workloads...", color = MaaSTextDim, fontSize = 13.sp)
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = null,
                        tint = MaaSTextDim,
                        modifier = Modifier.size(18.dp)
                    )
                },
                shape = RoundedCornerShape(50.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = com.wiperspace.maas.ui.theme.MaaSGreen,
                    unfocusedBorderColor = MaaSSurfaceBorder,
                    focusedContainerColor = MaaSSurface,
                    focusedTextColor = MaaSWhite,
                    unfocusedTextColor = MaaSWhite
                ),
                singleLine = true
            )

            Spacer(modifier = Modifier.height(16.dp))

            if (filteredServices.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (searchQuery.isBlank()) "No workloads deployed yet" else "No matching workloads",
                        color = MaaSTextDim,
                        fontSize = 13.sp
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(filteredServices, key = { it.id }) { service ->
                        val isDirectlyTunneled = tunnelInfo.status == TunnelStatus.CONNECTED &&
                            (tunnelInfo.targetPort == service.port || (tunnelInfo.targetServiceName != null && tunnelInfo.targetServiceName == service.name))
                        val isConnecting = tunnelInfo.status == TunnelStatus.CONNECTING &&
                            (tunnelInfo.targetPort == service.port || (tunnelInfo.targetServiceName != null && tunnelInfo.targetServiceName == service.name))
                        val activeUrl = if (isDirectlyTunneled || isConnecting) tunnelInfo.publicUrl else service.tunnelUrl
                        val isTunneled = isDirectlyTunneled || (!isConnecting && !activeUrl.isNullOrBlank())

                        ServiceCard(
                            service = service,
                            isTunneled = isTunneled,
                            tunnelUrl = activeUrl,
                            isTunnelConnecting = isConnecting,
                            onStart = { viewModel.startService(service.id) },
                            onStop = { viewModel.stopService(service.id) },
                            onRestart = { viewModel.restartService(service.id) },
                            onDelete = { viewModel.deleteService(service.id) },
                            onUpdate = { name, desc, port, domain ->
                                viewModel.updateService(service.id, name, desc, port, domain)
                            },
                            onStartQuickTunnel = {
                                viewModel.startQuickTunnelForPort(service.port, service.name)
                                Toast.makeText(context, "Initiating Quick Tunnel on :${service.port}...", Toast.LENGTH_SHORT).show()
                            },
                            onConfigureCustomDomain = {
                                syncedSelectedPort = service.port
                                serviceForCustomDomain = service
                            },
                            onDisconnectTunnel = {
                                viewModel.stopCloudflareTunnel()
                                Toast.makeText(context, "Disconnected tunnel. Workload active on localhost:${service.port}", Toast.LENGTH_SHORT).show()
                            },
                            onForwardToCloudflare = {
                                syncedSelectedPort = service.port
                                serviceForCustomDomain = service
                            },
                            onManageFiles = { activeFileServices = service }
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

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
        }

        activeFileServices?.let { s ->
            val dir = remember(s.id, serviceFileKey) { File(s.directoryPath) }
            val files = remember(s.id, serviceFileKey) { dir.listFiles()?.filter { it.isFile }?.toList() ?: emptyList() }

            AlertDialog(
                onDismissRequest = { activeFileServices = null },
                confirmButton = {
                    Button(
                        onClick = { activeFileServices = null },
                        colors = ButtonDefaults.buttonColors(containerColor = MaaSWhite, contentColor = Color(0xFF000000)),
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text("Close", fontWeight = FontWeight.Bold)
                    }
                },
                title = {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(text = "Files: ${s.name}", color = MaaSWhite, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(Color(0xFF1E1E1E))
                                .clickable {
                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    clipboard.setPrimaryClip(ClipData.newPlainText("Termux Path", "~/sites/${s.name}/"))
                                    Toast.makeText(context, "Copied Termux path: ~/sites/${s.name}/", Toast.LENGTH_SHORT).show()
                                }
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(imageVector = Icons.Default.ContentCopy, contentDescription = null, tint = MaaSTextDim, modifier = Modifier.size(10.dp))
                                Spacer(modifier = Modifier.width(3.dp))
                                Text(text = "Copy Path", color = MaaSTextDim, fontSize = 9.sp)
                            }
                        }
                    }
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Termux Path: ~/sites/${s.name}/",
                            color = MaaSEmerald,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                        Text(
                            text = "Folder: ${dir.absolutePath}",
                            color = MaaSTextDim,
                            fontSize = 9.sp,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 2
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Button(
                                onClick = { zipLauncher.launch("application/zip") },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(36.dp),
                                shape = RoundedCornerShape(6.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF222222), contentColor = MaaSWhite),
                                contentPadding = PaddingValues(horizontal = 6.dp)
                            ) {
                                Icon(Icons.Default.Archive, contentDescription = null, modifier = Modifier.size(12.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Upload ZIP", fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            }

                            Button(
                                onClick = { fileLauncher.launch("*/*") },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(36.dp),
                                shape = RoundedCornerShape(6.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF222222), contentColor = MaaSWhite),
                                contentPadding = PaddingValues(horizontal = 6.dp)
                            ) {
                                Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(12.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Upload File", fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            }
                        }

                        Text(
                            text = "FILES IN WORKLOAD (${files.size})",
                            color = MaaSTextDim,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )

                        if (files.isEmpty()) {
                            Text("No files found in directory.", color = MaaSTextDim, fontSize = 11.sp)
                        } else {
                            LazyColumn(modifier = Modifier.height(140.dp)) {
                                items(files) { f ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 3.dp)
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(Color(0xFF0D0D0D))
                                            .padding(horizontal = 8.dp, vertical = 5.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                            Icon(imageVector = Icons.Default.InsertDriveFile, contentDescription = null, tint = MaaSTextDim, modifier = Modifier.size(12.dp))
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                text = f.name,
                                                color = MaaSWhite,
                                                fontSize = 11.sp,
                                                fontFamily = FontFamily.Monospace,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                },
                containerColor = Color(0xFF141414),
                shape = RoundedCornerShape(12.dp)
            )
        }

        serviceForCustomDomain?.let { svc ->
            ServiceCustomDomainDialog(
                service = svc,
                viewModel = viewModel,
                onDismiss = { serviceForCustomDomain = null },
                onDeploySuccess = { url ->
                    serviceForCustomDomain = null
                    celebrationUrl = url
                    celebrationPort = svc.port
                    celebrationServiceName = svc.name
                }
            )
        }

        celebrationUrl?.let { url ->
            DeploymentSuccessDialog(
                url = url,
                port = celebrationPort,
                serviceName = celebrationServiceName,
                onDismiss = { celebrationUrl = null }
            )
        }
    }
}

@Composable
fun ServiceCustomDomainDialog(
    service: ServiceItem,
    viewModel: MaaSViewModel,
    onDismiss: () -> Unit,
    onDeploySuccess: (String) -> Unit
) {
    val context = LocalContext.current
    val cfConfig by viewModel.cfConfig.collectAsState()
    val managedDnsRecords by viewModel.managedDnsRecords.collectAsState()
    val availableZones = remember(cfConfig) { cfConfig.accountInfo?.zones ?: emptyList() }

    var selectedZoneIndex by remember { mutableStateOf(0) }
    var isCustomApex by remember { mutableStateOf(false) }
    var customApexInput by remember { mutableStateOf("") }

    var userSubdomain by remember { mutableStateOf(true) }
    val defaultSub = remember(service.name) {
        service.name.lowercase().filter { it.isLetterOrDigit() || it == '-' }.trim('-').ifBlank { "app" }
    }
    var subdomainInput by remember { mutableStateOf(defaultSub) }

    var isDeploying by remember { mutableStateOf(false) }
    var deployStepText by remember { mutableStateOf("") }
    var showConflictAlert by remember { mutableStateOf(false) }
    var conflictingRecord by remember { mutableStateOf<CloudflareDnsRecord?>(null) }

    val activeZone = if (availableZones.isNotEmpty() && !isCustomApex) {
        availableZones.getOrNull(selectedZoneIndex) ?: availableZones.first()
    } else {
        CloudflareZone(
            id = "",
            name = customApexInput.trim().ifBlank {
                if (cfConfig.customDomain.isNotEmpty()) cfConfig.customDomain.substringAfter(".", cfConfig.customDomain) else "example.com"
            },
            status = "active"
        )
    }

    val cleanSub = subdomainInput.trim().lowercase().removePrefix(".").removeSuffix(".")
    val previewFullDomain = if (userSubdomain && cleanSub.isNotEmpty() && cleanSub != "@") {
        "$cleanSub.${activeZone.name}"
    } else {
        activeZone.name
    }

    val performDeploy = {
        isDeploying = true
        deployStepText = "Connecting..."
        viewModel.deployCustomDomainTunnel(
            zone = activeZone,
            subdomain = if (userSubdomain) cleanSub else "",
            targetPort = service.port,
            serviceName = service.name,
            onProgress = { step -> deployStepText = step },
            onComplete = { success, liveUrl, msg ->
                isDeploying = false
                if (success && liveUrl != null) {
                    onDeploySuccess(liveUrl)
                } else {
                    Toast.makeText(context, "Deploy error: $msg", Toast.LENGTH_LONG).show()
                }
            }
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF0F172A),
        shape = RoundedCornerShape(14.dp),
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xFF1E3A5F)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(imageVector = Icons.Default.Public, contentDescription = null, tint = Color(0xFF60A5FA), modifier = Modifier.size(18.dp))
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Text(
                        text = "Assign Custom Domain",
                        color = MaaSWhite,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${service.name} (Port :${service.port})",
                        color = MaaSTextDim,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "1. TARGET DOMAIN / ZONE",
                    color = Color(0xFF94A3B8),
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
                if (availableZones.isNotEmpty()) {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        itemsIndexed(availableZones) { idx, z ->
                            val isSel = !isCustomApex && selectedZoneIndex == idx
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(if (isSel) Color(0xFF1D4ED8) else Color(0xFF1E293B))
                                    .border(
                                        1.dp,
                                        if (isSel) Color(0xFF60A5FA) else Color(0xFF334155),
                                        RoundedCornerShape(4.dp)
                                    )
                                    .clickable {
                                        selectedZoneIndex = idx
                                        isCustomApex = false
                                    }
                                    .padding(horizontal = 8.dp, vertical = 5.dp)
                            ) {
                                Text(
                                    text = z.name,
                                    color = if (isSel) MaaSWhite else MaaSTextDim,
                                    fontSize = 10.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal
                                )
                            }
                        }
                    }
                }

                Text(
                    text = "2. SUBDOMAIN CONFIGURATION",
                    color = Color(0xFF94A3B8),
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (userSubdomain) Color(0xFF064E3B) else Color(0xFF1E293B))
                            .border(1.dp, if (userSubdomain) Color(0xFF10B981) else Color(0xFF334155), RoundedCornerShape(6.dp))
                            .clickable { userSubdomain = true }
                            .padding(vertical = 7.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Yes, Subdomain",
                            color = if (userSubdomain) Color(0xFF34D399) else MaaSTextDim,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (!userSubdomain) Color(0xFF064E3B) else Color(0xFF1E293B))
                            .border(1.dp, if (!userSubdomain) Color(0xFF10B981) else Color(0xFF334155), RoundedCornerShape(6.dp))
                            .clickable { userSubdomain = false }
                            .padding(vertical = 7.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "No, Root Domain",
                            color = if (!userSubdomain) Color(0xFF34D399) else MaaSTextDim,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                if (userSubdomain) {
                    OutlinedTextField(
                        value = subdomainInput,
                        onValueChange = { subdomainInput = it },
                        placeholder = { Text("Subdomain prefix (e.g. maas, api)", color = MaaSTextDim, fontSize = 11.sp) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MaaSEmerald,
                            unfocusedBorderColor = Color(0xFF334155),
                            focusedTextColor = MaaSWhite,
                            unfocusedTextColor = MaaSWhite
                        ),
                        textStyle = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                    )
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color(0xFF071912))
                        .border(1.dp, MaaSEmerald.copy(alpha = 0.5f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(imageVector = Icons.Default.Link, contentDescription = null, tint = MaaSEmerald, modifier = Modifier.size(13.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Live URL: https://$previewFullDomain",
                            color = MaaSEmerald,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val existing = managedDnsRecords.find {
                        it.name.equals(
                            previewFullDomain,
                            ignoreCase = true
                        )
                    }
                    if (existing != null) {
                        conflictingRecord = existing
                        showConflictAlert = true
                    } else {
                        performDeploy()
                    }
                },
                enabled = !isDeploying,
                colors = ButtonDefaults.buttonColors(containerColor = MaaSEmerald, contentColor = Color(0xFF000000)),
                shape = RoundedCornerShape(6.dp)
            ) {
                if (isDeploying) {
                    CircularProgressIndicator(modifier = Modifier.size(14.dp), color = Color(0xFF000000), strokeWidth = 2.dp)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(text = "Deploying: $deployStepText", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(imageVector = Icons.Default.CloudUpload, contentDescription = null, tint = Color(0xFF000000), modifier = Modifier.size(13.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(text = "Deploy Domain", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        },
        dismissButton = {
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1E293B), contentColor = MaaSTextDim),
                shape = RoundedCornerShape(6.dp)
            ) {
                Text(text = "Cancel", fontSize = 11.sp)
            }
        }
    )

    if (showConflictAlert) {
        val existing = conflictingRecord
        AlertDialog(
            onDismissRequest = { showConflictAlert = false },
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
                    " (currently assigned to ${existing.serviceName} on port :${existing.targetPort ?: "unknown"})"
                } else if (existing?.content != null) {
                    " (currently pointing to ${existing.content})"
                } else ""
                Text(
                    text = "A DNS record for '$previewFullDomain' already exists$routeInfo.\n\nDo you want to delete and replace the existing record to route to ${service.name} (Port :${service.port})?",
                    color = Color(0xFF94A3B8),
                    fontSize = 12.sp,
                    lineHeight = 18.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showConflictAlert = false
                        performDeploy()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEF4444), contentColor = Color(0xFFFFFFFF)),
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text("Replace & Delete Existing", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                Button(
                    onClick = { showConflictAlert = false },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1E293B), contentColor = Color(0xFF94A3B8)),
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text("Cancel", fontSize = 11.sp)
                }
            }
        )
    }
}

@Composable
fun DomainsAndRoutingView(
    viewModel: MaaSViewModel,
    initialPort: Int = 3000
) {
    val context = LocalContext.current
    val services by viewModel.services.collectAsState()
    val cfConfig by viewModel.cfConfig.collectAsState()
    val tunnelInfo by viewModel.tunnelInfo.collectAsState()
    val managedDnsRecords by viewModel.managedDnsRecords.collectAsState()

    var apiTokenInput by remember { mutableStateOf("") }
    var isVerifyingToken by remember { mutableStateOf(false) }
    var isTokenCardOpen by remember { mutableStateOf(false) }

    val availableZones = remember(cfConfig) { cfConfig.accountInfo?.zones ?: emptyList() }
    var selectedZoneIndex by remember { mutableStateOf(0) }
    var isCustomDomainSelected by remember { mutableStateOf(false) }
    var customZoneInput by remember { mutableStateOf("") }
    var isFetchingDns by remember { mutableStateOf(false) }
    var useSubdomain by remember { mutableStateOf(true) }
    var subdomainInput by remember { mutableStateOf("maas") }
    var recordType by remember { mutableStateOf("CNAME") } // "CNAME", "TXT"
    var selectedPort by remember(initialPort) { mutableIntStateOf(initialPort) }
    var customPortInput by remember { mutableStateOf("") }
    var isCustomPortSelected by remember { mutableStateOf(false) }
    var isProxied by remember { mutableStateOf(true) }
    var txtContentInput by remember { mutableStateOf("") }
    var isDeployingDns by remember { mutableStateOf(false) }
    var deployStepText by remember { mutableStateOf("") }
    var celebrationUrl by remember { mutableStateOf<String?>(null) }
    var showConflictConfirm by remember { mutableStateOf(false) }
    var conflictingDnsRecord by remember { mutableStateOf<CloudflareDnsRecord?>(null) }

    var mapPortInput by remember { mutableStateOf("") }
    var mapNameInput by remember { mutableStateOf("") }

    val activeTunnels = services.filter { !it.tunnelUrl.isNullOrEmpty() }

    val currentZoneName = if (availableZones.isNotEmpty() && !isCustomDomainSelected) {
        availableZones.getOrNull(selectedZoneIndex)?.name ?: availableZones.first().name
    } else {
        customZoneInput.ifBlank { "example.com" }
    }

    val previewSubdomain = subdomainInput.trim().lowercase().removePrefix(".").removeSuffix(".")
    val previewFullDomain = if (useSubdomain && previewSubdomain.isNotEmpty() && previewSubdomain != "@") {
        "$previewSubdomain.$currentZoneName"
    } else {
        currentZoneName
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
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
                        Icon(
                            imageVector = Icons.Default.CloudDone,
                            contentDescription = null,
                            tint = MaaSEmerald,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "PUBLIC EDGE DOMAINS",
                            color = MaaSWhite,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            letterSpacing = 1.sp,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Text(
                        text = "${activeTunnels.size} active",
                        color = if (activeTunnels.isNotEmpty()) MaaSEmerald else MaaSTextDim,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 1,
                        softWrap = false
                    )
                }

                Text(
                    text = "Global Cloudflare Anycast SSL tunnels routing directly to your phone",
                    color = MaaSTextDim,
                    fontSize = 11.sp
                )
            }
        }

        if (activeTunnels.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Color(0xFF0B1017),
                    border = BorderStroke(1.dp, Color(0xFF1E2838)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = Icons.Default.CloudDone,
                            contentDescription = null,
                            tint = Color(0xFF60A5FA),
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "No Public Edge Tunnels Active",
                            color = MaaSWhite,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Deploy a custom subdomain below or tap 'Connect' on any workload to expose an instant public HTTPS domain.",
                            color = MaaSTextDim,
                            fontSize = 11.sp,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                    }
                }
            }
        } else {
            items(activeTunnels) { s ->
                val url = s.tunnelUrl ?: ""
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Color(0xFF081510),
                    border = BorderStroke(1.dp, MaaSEmerald.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f, fill = false)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(MaaSEmerald)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "TLS 1.3 SECURE - EDGE PROXY",
                                    color = MaaSEmerald,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                text = "Disconnect",
                                color = Color(0xFFEF4444),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .clickable { viewModel.stopCloudflareTunnel() }
                                    .padding(horizontal = 4.dp, vertical = 2.dp)
                            )
                        }

                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = url,
                            color = MaaSWhite,
                            fontSize = 13.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )

                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Routes to: localhost:${s.port} (${s.name})",
                            color = MaaSTextDim,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = MaaSEmerald,
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable {
                                        try {
                                            val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))
                                            context.startActivity(intent)
                                        } catch (_: Exception) {
                                            Toast.makeText(context, "Could not open browser", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                            ) {
                                Box(
                                    modifier = Modifier.padding(vertical = 7.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "Open in Browser",
                                        color = Color(0xFF000000),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = FontFamily.Monospace,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }

                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = Color(0xFF132A1F),
                                border = BorderStroke(1.dp, MaaSEmerald.copy(alpha = 0.4f)),
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable {
                                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        clipboard.setPrimaryClip(ClipData.newPlainText("Public URL", url))
                                        Toast.makeText(context, "Copied: $url", Toast.LENGTH_SHORT).show()
                                    }
                            ) {
                                Box(
                                    modifier = Modifier.padding(vertical = 7.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "Copy Link",
                                        color = MaaSEmerald,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = FontFamily.Monospace,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        item{
            val isConnected = cfConfig.apiToken.isNotBlank() && cfConfig.accountInfo?.isVerified == true
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = if (isConnected) Color(0xFF0A1620) else Color(0xFF11141B),
                border = BorderStroke(1.dp, if (isConnected) Color(0xFF1B3D5E) else Color(0xFF263044)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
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
                                imageVector = Icons.Default.Public,
                                contentDescription = null,
                                tint = if (isConnected) Color(0xFF38BDF8) else Color(0xFF60A5FA),
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "CLOUDFLARE ACCOUNT SYNC",
                                color = MaaSWhite,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace,
                                letterSpacing = 1.sp,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        if (isConnected) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(Color(0xFF162D45))
                                    .clickable {
                                        viewModel.refreshCloudflareZones { success, zones, msg ->
                                            Toast.makeText(
                                                context,
                                                if (success) "Synced ${zones.size} domain(s)" else msg,
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    }
                                    .padding(horizontal = 6.dp, vertical = 3.dp)
                            ) {
                                Icon(Icons.Default.Refresh, contentDescription = "Sync", tint = Color(0xFF38BDF8), modifier = Modifier.size(11.dp))
                                Spacer(modifier = Modifier.width(3.dp))
                                Text("Re-sync", color = Color(0xFF38BDF8), fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                            }
                        } else {
                            Text(
                                text = if (isTokenCardOpen) "Hide" else "Connect",
                                color = Color(0xFF60A5FA),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .clickable { isTokenCardOpen = !isTokenCardOpen }
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }

                    if (isConnected) {
                        Spacer(modifier = Modifier.height(6.dp))
                        val accName = cfConfig.accountInfo?.name?.ifBlank { null } ?: cfConfig.verifiedAccountEmail ?: "Connected"
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = accName,
                                color = Color(0xFF7DD3FC),
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "${availableZones.size} domain(s) fetched",
                                color = Color(0xFF38BDF8),
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                maxLines = 1,
                                softWrap = false
                            )
                        }

                        if (availableZones.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Domains: " + availableZones.joinToString(", ") { it.name },
                                color = MaaSTextDim,
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    } else if (isTokenCardOpen || cfConfig.apiToken.isBlank()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Enter your Cloudflare API token (ensure Zone:DNS Edit and Zone:Read permissions are allowed) to automatically manage subdomains and DNS.",
                            color = MaaSTextDim,
                            fontSize = 10.sp
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedTextField(
                            value = apiTokenInput,
                            onValueChange = { apiTokenInput = it },
                            placeholder = { Text("Paste Cloudflare API Token...", color = MaaSTextDim, fontSize = 11.sp) },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(6.dp),
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = Color(0xFF60A5FA),
                                unfocusedBorderColor = Color(0xFF263044),
                                focusedTextColor = MaaSWhite,
                                unfocusedTextColor = MaaSWhite
                            )
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Button(
                            onClick = {
                                if (apiTokenInput.isNotBlank()) {
                                    isVerifyingToken = true
                                    viewModel.verifyCloudflareToken(apiTokenInput) { success, msg ->
                                        isVerifyingToken = false
                                        Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                                        if (success) {
                                            apiTokenInput = ""
                                            isTokenCardOpen = false
                                        }
                                    }
                                } else {
                                    Toast.makeText(context, "Please paste an API token", Toast.LENGTH_SHORT).show()
                                }
                            },
                            enabled = !isVerifyingToken,
                            shape = RoundedCornerShape(6.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2563EB)),
                            modifier = Modifier.fillMaxWidth().height(36.dp)
                        ) {
                            if (isVerifyingToken) {
                                CircularProgressIndicator(modifier = Modifier.size(14.dp), color = MaaSWhite, strokeWidth = 2.dp)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Verifying & Fetching Zones...", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            } else {
                                Icon(Icons.Default.VpnKey, contentDescription = null, modifier = Modifier.size(12.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Verify & Fetch Domains from Cloudflare", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }

        item {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = Color(0xFF11161D),
                border = BorderStroke(1.dp, Color(0xFF1C2430)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = null,
                            tint = MaaSGreen,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "AUTOMATED CLOUDFLARE DNS & SUBDOMAIN",
                            color = MaaSWhite,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            letterSpacing = 1.sp
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "1. TARGET DOMAIN / ZONE",
                            color = Color(0xFF94A3B8),
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color(0xFF132B1F))
                                .border(1.dp, Color(0xFF1E5034), RoundedCornerShape(6.dp))
                                .clickable {
                                    val activeZone = if (availableZones.isNotEmpty() && !isCustomDomainSelected) {
                                        availableZones.getOrNull(selectedZoneIndex) ?: availableZones.first()
                                    } else null

                                    isFetchingDns = true
                                    if (activeZone != null && activeZone.id.isNotBlank()) {
                                        viewModel.fetchDnsRecordsForZone(activeZone.id) { success, records, msg ->
                                            isFetchingDns = false
                                            Toast.makeText(context, if (success) "Loaded ${records.size} DNS record(s)" else msg, Toast.LENGTH_SHORT).show()
                                        }
                                    } else {
                                        viewModel.fetchDnsRecordsForDomain(currentZoneName) { success, records, msg ->
                                            isFetchingDns = false
                                            Toast.makeText(
                                                context,
                                                if (success) "Loaded ${records.size} DNS record(s)" else msg,
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    }
                                }
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            if (isFetchingDns) {
                                CircularProgressIndicator(modifier = Modifier.size(10.dp), color = MaaSGreen, strokeWidth = 1.5.dp)
                            } else {
                                Icon(Icons.Default.Refresh, contentDescription = "Fetch DNS", tint = MaaSGreen, modifier = Modifier.size(10.dp))
                            }
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Fetch Live DNS", color = MaaSGreen, fontSize = 9.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))
                    if (availableZones.isNotEmpty()) {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            itemsIndexed(availableZones) { idx, z ->
                                val isSelected = !isCustomDomainSelected && selectedZoneIndex == idx
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(if (isSelected) Color(0xFF132B1F) else Color(0xFF151C26))
                                        .border(1.dp, if (isSelected) MaaSGreen else Color(0xFF222D3D), RoundedCornerShape(6.dp))
                                        .clickable {
                                            selectedZoneIndex = idx
                                            isCustomDomainSelected = false
                                        }
                                        .padding(horizontal = 10.dp, vertical = 6.dp)
                                ) {
                                    Text(
                                        text = z.name,
                                        color = if (isSelected) MaaSGreen else MaaSTextDim,
                                        fontSize = 11.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                        fontFamily = FontFamily.Monospace,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                            item {
                                val isSelected = isCustomDomainSelected
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(if (isSelected) Color(0xFF132B1F) else Color(0xFF151C26))
                                        .border(1.dp, if (isSelected) MaaSGreen else Color(0xFF222D3D), RoundedCornerShape(6.dp))
                                        .clickable { isCustomDomainSelected = true }
                                        .padding(horizontal = 10.dp, vertical = 6.dp)
                                ) {
                                    Text(
                                        text = "+ Custom Domain",
                                        color = if (isSelected) MaaSGreen else MaaSTextDim,
                                        fontSize = 11.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                        fontFamily = FontFamily.Monospace,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                        if (isCustomDomainSelected) {
                            Spacer(modifier = Modifier.height(6.dp))
                            OutlinedTextField(
                                value = customZoneInput,
                                onValueChange = { customZoneInput = it },
                                placeholder = { Text("e.g. example.com or mydomain.com", color = MaaSTextDim, fontSize = 11.sp) },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(6.dp),
                                singleLine = true,
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = MaaSGreen,
                                    unfocusedBorderColor = Color(0xFF26354D),
                                    focusedTextColor = MaaSWhite,
                                    unfocusedTextColor = MaaSWhite
                                )
                            )
                        }
                    } else {
                        OutlinedTextField(
                            value = customZoneInput,
                            onValueChange = { customZoneInput = it },
                            placeholder = { Text("e.g. example.com or mydomain.com", color = MaaSTextDim, fontSize = 11.sp) },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(6.dp),
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = MaaSGreen,
                                unfocusedBorderColor = Color(0xFF26354D),
                                focusedTextColor = MaaSWhite,
                                unfocusedTextColor = MaaSWhite
                            )
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Text(
                        text = "2. DO YOU NEED SUBDOMAIN?",
                        color = Color(0xFF94A3B8),
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (useSubdomain) Color(0xFF132B1F) else Color(0xFF151C26))
                                .border(1.dp, if (useSubdomain) MaaSGreen else Color(0xFF222D3D), RoundedCornerShape(8.dp))
                                .clickable { useSubdomain = true }
                                .padding(horizontal = 8.dp, vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    text = "Yes, Subdomain",
                                    color = if (useSubdomain) MaaSGreen else MaaSTextDim,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    softWrap = false
                                )
                                Text(
                                    text = "e.g. app.$currentZoneName",
                                    color = if (useSubdomain) Color(0xFF86EFAC) else MaaSTextMuted,
                                    fontSize = 9.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (!useSubdomain) Color(0xFF132B1F) else Color(0xFF151C26), RoundedCornerShape(8.dp))
                                .border(1.dp, if (!useSubdomain) MaaSGreen else Color(0xFF222D3D), RoundedCornerShape(8.dp))
                                .clickable { useSubdomain = false }
                                .padding(horizontal = 8.dp, vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    text = "No, Root Domain",
                                    color = if (!useSubdomain) MaaSGreen else MaaSTextDim,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    softWrap = false
                                )
                                Text(
                                    text = currentZoneName,
                                    color = if (!useSubdomain) Color(0xFF86EFAC) else MaaSTextMuted,
                                    fontSize = 9.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (useSubdomain) {
                            Column(modifier = Modifier.weight(0.55f)) {
                                Text(
                                    text = "SUBDOMAIN PREFIX",
                                    color = Color(0xFF94A3B8),
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                OutlinedTextField(
                                    value = subdomainInput,
                                    onValueChange = { subdomainInput = it },
                                    placeholder = { Text("e.g. app or api", color = MaaSTextDim, fontSize = 11.sp) },
                                    modifier = Modifier.fillMaxWidth(),
                                    singleLine = true,
                                    shape = RoundedCornerShape(6.dp),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = MaaSGreen,
                                        unfocusedBorderColor = Color(0xFF26354D),
                                        focusedTextColor = MaaSWhite,
                                        unfocusedTextColor = MaaSWhite
                                    )
                                )
                            }
                        }

                        Column(modifier = Modifier.weight(if (useSubdomain) 0.45f else 1f)) {
                            Text(
                                text = "DNS RECORD TYPE",
                                color = Color(0xFF94A3B8),
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Color(0xFF0D1219))
                                    .border(1.dp, Color(0xFF1F2A38), RoundedCornerShape(6.dp))
                                    .padding(3.dp)
                            ) {
                                listOf("CNAME", "TXT").forEach { t ->
                                    val isSel = recordType == t
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(if (isSel) Color(0xFF132B1F) else Color.Transparent)
                                            .border(
                                                1.dp,
                                                if (isSel) MaaSGreen else Color.Transparent,
                                                RoundedCornerShape(4.dp)
                                            )
                                            .clickable { recordType = t }
                                            .fillMaxSize(),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = t,
                                            color = if (isSel) MaaSGreen else MaaSTextDim,
                                            fontSize = 11.sp,
                                            fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal,
                                            fontFamily = FontFamily.Monospace
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(0xFF0B1712))
                            .border(1.dp, Color(0xFF1E5034), RoundedCornerShape(6.dp))
                            .padding(horizontal = 10.dp, vertical = 7.dp)
                    ) {
                        Text(
                            text = "URL: https://$previewFullDomain",
                            color = MaaSGreen,
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    if (recordType == "CNAME") {
                        Text(
                            text = "3. ROUTE TO LOCAL WORKLOADS / PORT",
                            color = Color(0xFF94A3B8),
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                        Spacer(modifier = Modifier.height(4.dp))

                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            items(services) { s ->
                                val isSel = !isCustomPortSelected && selectedPort == s.port
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(if (isSel) Color(0xFF132B1F) else Color(0xFF151C26))
                                        .border(1.dp, if (isSel) MaaSGreen else Color(0xFF222D3D), RoundedCornerShape(6.dp))
                                        .clickable {
                                            selectedPort = s.port
                                            isCustomPortSelected = false
                                        }
                                        .padding(horizontal = 9.dp, vertical = 6.dp)
                                ) {
                                    Text(
                                        text = ":${s.port} (${s.name})",
                                        color = if (isSel) MaaSGreen else MaaSTextDim,
                                        fontSize = 11.sp,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal
                                    )
                                }
                            }
                            item {
                                val isSel = isCustomPortSelected
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(if (isSel) Color(0xFF132B1F) else Color(0xFF151C26))
                                        .border(1.dp, if (isSel) MaaSGreen else Color(0xFF222D3D), RoundedCornerShape(6.dp))
                                        .clickable { isCustomPortSelected = true }
                                        .padding(horizontal = 9.dp, vertical = 6.dp)
                                ) {
                                    Text(
                                        text = "+ Custom Port",
                                        color = if (isSel) MaaSGreen else MaaSTextDim,
                                        fontSize = 11.sp,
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
                                placeholder = { Text("Port number e.g. 8080", color = MaaSTextDim, fontSize = 11.sp) },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(6.dp),
                                singleLine = true,
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = MaaSGreen,
                                    unfocusedBorderColor = Color(0xFF26354D),
                                    focusedTextColor = MaaSWhite,
                                    unfocusedTextColor = MaaSWhite
                                )
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color(0xFF0E1827))
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f, fill = false)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(if (isProxied) Color(0xFFF97316) else Color(0xFF6B7280))
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Column {
                                    Text(
                                        text = if (isProxied) "Cloudflare Proxied (Orange Cloud)" else "DNS Only (No SSL Proxy)",
                                        color = if (isProxied) Color(0xFFF97316) else MaaSTextDim,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = FontFamily.Monospace,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "Anycast DDoS protection + Free Edge SSL certificate",
                                        color = MaaSTextDim,
                                        fontSize = 9.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Switch(
                                checked = isProxied,
                                onCheckedChange = { isProxied = it },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = Color(0xFFFFFFFF),
                                    checkedTrackColor = Color(0xFFF97316),
                                    uncheckedThumbColor = MaaSTextDim,
                                    uncheckedTrackColor = Color(0xFF263044)
                                )
                            )
                        }
                    } else {
                        Text(
                            text = "3. TXT RECORD CONTENT",
                            color = Color(0xFF94A3B8),
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        OutlinedTextField(
                            value = txtContentInput,
                            onValueChange = { txtContentInput = it },
                            placeholder = { Text("e.g. v=spf1 include:_spf.google.com ~all", color = MaaSTextDim, fontSize = 11.sp) },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(6.dp),
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = Color(0xFF60A5FA),
                                unfocusedBorderColor = Color(0xFF26354D),
                                focusedTextColor = MaaSWhite,
                                unfocusedTextColor = MaaSWhite
                            )
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    val executeDeploy = {
                        val activeZone = if (availableZones.isNotEmpty() && !isCustomDomainSelected) {
                            availableZones.getOrNull(selectedZoneIndex) ?: availableZones.first()
                        } else {
                            CloudflareZone(
                                id = "",
                                name = customZoneInput.trim().ifBlank { "example.com" },
                                status = "active"
                            )
                        }

                        val effectivePort = if (isCustomPortSelected) {
                            customPortInput.toIntOrNull() ?: 8080
                        } else {
                            selectedPort
                        }

                        val targetService = services.find { it.port == effectivePort }

                        isDeployingDns = true
                        if (recordType == "CNAME") {
                            deployStepText = "Connecting..."
                            viewModel.deployCustomDomainTunnel(
                                zone = activeZone,
                                subdomain = if (useSubdomain) previewSubdomain else "",
                                targetPort = effectivePort,
                                serviceName = targetService?.name,
                                onProgress = { step -> deployStepText = step },
                                onComplete = { success, liveUrl, msg ->
                                    isDeployingDns = false
                                    if (success && liveUrl != null) {
                                        celebrationUrl = liveUrl
                                    } else {
                                        Toast.makeText(context, "Deploy error: $msg", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            )
                        } else {
                            deployStepText = "Creating TXT record..."
                            viewModel.configureCloudflareSubdomain(
                                zone = activeZone,
                                subdomain = if (useSubdomain) previewSubdomain else "",
                                recordType = recordType,
                                targetPort = effectivePort,
                                serviceName = targetService?.name,
                                proxied = isProxied,
                                txtContent = txtContentInput
                            ) { success, msg, _ ->
                                isDeployingDns = false
                                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                                if (success) {
                                    txtContentInput = ""
                                }
                            }
                        }
                    }

                    Button(
                        onClick = {
                            val existing = managedDnsRecords.find { it.name.equals(previewFullDomain, ignoreCase = true) }
                            if (existing != null) {
                                conflictingDnsRecord = existing
                                showConflictConfirm = true
                            } else {
                                executeDeploy()
                            }
                        },
                        enabled = !isDeployingDns,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaaSGreen,
                            contentColor = Color(0xFF000000)
                        ),
                        shape = RoundedCornerShape(50.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        if (isDeployingDns) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), color = Color(0xFF000000), strokeWidth = 2.dp)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Deploying: $deployStepText",
                                color = Color(0xFF000000),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace,
                                maxLines = 1,
                                softWrap = false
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
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                                )
                            }
                        }
                    }

                    if (showConflictConfirm) {
                        val existing = conflictingDnsRecord
                        val effectivePort = if (isCustomPortSelected) customPortInput.toIntOrNull() ?: 8080 else selectedPort
                        val targetService = services.find { it.port == effectivePort }
                        AlertDialog(
                            onDismissRequest = { showConflictConfirm = false },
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
                                    " (currently assigned to ${existing.serviceName} on port :${existing.targetPort ?: "unknown"})"
                                } else if (existing?.content != null) {
                                    " (currently pointing to ${existing.content})"
                                } else ""
                                Text(
                                    text = "A DNS record for '$previewFullDomain' already exists$routeInfo.\n\nDo you want to delete and replace the existing record to route to ${targetService?.name ?: "workload"} (Port :$effectivePort)?",
                                    color = Color(0xFF94A3B8),
                                    fontSize = 12.sp,
                                    lineHeight = 18.sp
                                )
                            },
                            confirmButton = {
                                Button(
                                    onClick = {
                                        showConflictConfirm = false
                                        executeDeploy()
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEF4444), contentColor = Color(0xFFFFFFFF)),
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Text("Replace & Delete Existing", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                }
                            },
                            dismissButton = {
                                Button(
                                    onClick = { showConflictConfirm = false },
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1E293B), contentColor = Color(0xFF94A3B8)),
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Text("Cancel", fontSize = 11.sp)
                                }
                            }
                        )
                    }
                }
            }
        }

        if (managedDnsRecords.isNotEmpty()) {
            item {
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Language, contentDescription = null, tint = Color(0xFF60A5FA), modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "CLOUDFLARE MANAGED DNS RECORDS",
                                color = MaaSWhite,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace,
                                letterSpacing = 1.sp
                            )
                        }
                        Text(
                            text = "${managedDnsRecords.size} records",
                            color = Color(0xFF60A5FA),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                    Text(
                        text = "Subdomains and verification records deployed to Cloudflare DNS",
                        color = MaaSTextDim,
                        fontSize = 11.sp
                    )
                }
            }

            item {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Color(0xFF0B1017),
                    border = BorderStroke(1.dp, Color(0xFF1E2D44)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        managedDnsRecords.forEachIndexed { index, rec ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 5.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(3.dp))
                                                .background(if (rec.type == "CNAME") Color(0xFF1E3A5A) else Color(0xFF332014))
                                                .padding(horizontal = 4.dp, vertical = 1.dp)
                                        ) {
                                            Text(
                                                text = rec.type,
                                                color = if (rec.type == "CNAME") Color(0xFF60A5FA) else Color(0xFFF97316),
                                                fontSize = 9.sp,
                                                fontWeight = FontWeight.Bold,
                                                fontFamily = FontFamily.Monospace
                                            )
                                        }

                                        if (rec.proxied) {
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(3.dp))
                                                    .background(Color(0xFF2E170A))
                                                    .border(1.dp, Color(0xFFF97316).copy(alpha = 0.5f), RoundedCornerShape(3.dp))
                                                    .padding(horizontal = 4.dp, vertical = 1.dp)
                                            ) {
                                                Text(
                                                    text = "PROXIED",
                                                    color = Color(0xFFF97316),
                                                    fontSize = 8.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    fontFamily = FontFamily.Monospace
                                                )
                                            }
                                        }

                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = rec.name,
                                            color = MaaSWhite,
                                            fontSize = 11.sp,
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = if (rec.targetPort != null) "Routes to: localhost:${rec.targetPort} (${rec.serviceName ?: "Workload"})" else "Content: ${rec.content}",
                                        color = MaaSTextDim,
                                        fontSize = 10.sp,
                                        fontFamily = FontFamily.Monospace,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    if (rec.type == "CNAME") {
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(4.dp))
                                                .background(Color(0xFF132A1F))
                                                .clickable {
                                                    try {
                                                        val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://${rec.name}"))
                                                        context.startActivity(intent)
                                                    } catch (_: Exception) {
                                                        Toast.makeText(context, "Could not open browser", Toast.LENGTH_SHORT).show()
                                                    }
                                                }
                                                .padding(horizontal = 6.dp, vertical = 3.dp)
                                        ) {
                                            Text("Open", color = MaaSEmerald, fontSize = 9.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                                        }
                                    }
                                    Box(
                                        modifier = Modifier
                                            .size(24.dp)
                                            .clip(RoundedCornerShape(4.dp))
                                            .clickable {
                                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                                val copyText = if (rec.type == "CNAME") "https://${rec.name}" else rec.content
                                                clipboard.setPrimaryClip(ClipData.newPlainText("DNS record", copyText))
                                                Toast.makeText(context, "Copied: $copyText", Toast.LENGTH_SHORT).show()
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Default.ContentCopy, contentDescription = "Copy", tint = MaaSTextDim, modifier = Modifier.size(12.dp))
                                    }

                                    Box(
                                        modifier = Modifier
                                            .size(24.dp)
                                            .clip(RoundedCornerShape(4.dp))
                                            .clickable {
                                                viewModel.deleteDnsRecord(rec.zoneId, rec.id) { _, msg ->
                                                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                                }
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Default.Delete, contentDescription = "Delete", tint = Color(0xFFEF4444), modifier = Modifier.size(12.dp))
                                    }
                                }
                            }
                            if (index < managedDnsRecords.size - 1) {
                                HorizontalDivider(color = Color(0xFF161E2C), thickness = 1.dp, modifier = Modifier.padding(vertical = 4.dp))
                            }
                        }
                    }
                }
            }
        } else {
            item {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Color(0xFF0B1017),
                    border = BorderStroke(1.dp, Color(0xFF1E2838)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = Icons.Default.Language,
                            contentDescription = null,
                            tint = Color(0xFF60A5FA),
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "No Cloudflare DNS Records Yet",
                            color = MaaSWhite,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Auto-configure a custom subdomain above or tap 'Fetch Live DNS' to pull your records from Cloudflare API.",
                            color = MaaSTextDim,
                            fontSize = 10.sp,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                    }
                }
            }
        }

        item {
            Spacer(modifier = Modifier.height(4.dp))
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Language,
                        contentDescription = null,
                        tint = Color(0xFF60A5FA),
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "INTERNAL MESH DNS (*.maas.internal)",
                        color = MaaSWhite,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        letterSpacing = 1.sp
                    )
                }
                Text(
                    text = "Zero-config inter-service discovery across PRoot Ubuntu & Android localhost",
                    color = MaaSTextDim,
                    fontSize = 11.sp
                )
            }
        }
        item {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = Color(0xFF0B0E14),
                border = BorderStroke(1.dp, Color(0xFF1B2332)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(10.dp)) {
                    services.forEachIndexed { index, s ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 5.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = s.domain ?: "${s.name}.maas.internal",
                                    color = MaaSWhite,
                                    fontSize = 12.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "Target: 127.0.0.1:${s.port} - ${s.type.displayName}",
                                    color = MaaSTextDim,
                                    fontSize = 10.sp,
                                    fontFamily = FontFamily.Monospace,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(Color(0xFF132032))
                                        .border(1.dp, Color(0xFF243B5A), RoundedCornerShape(4.dp))
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        text = ":${s.port}",
                                        color = Color(0xFF60A5FA),
                                        fontSize = 10.sp,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold
                                    )
                                }

                                Box(
                                    modifier = Modifier
                                        .size(24.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                        .clickable {
                                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                            val domainStr = "http://${s.domain ?: "${s.name}.maas.internal"}"
                                            clipboard.setPrimaryClip(ClipData.newPlainText("Internal domain", domainStr))
                                            Toast.makeText(context, "Copied: $domainStr", Toast.LENGTH_SHORT).show()
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.ContentCopy,
                                        contentDescription = "Copy",
                                        tint = MaaSTextDim,
                                        modifier = Modifier.size(12.dp)
                                    )
                                }
                            }
                        }
                        if (index < services.size - 1) {
                            HorizontalDivider(color = Color(0xFF161E2C), thickness = 1.dp, modifier = Modifier.padding(vertical = 4.dp))
                        }
                    }
                }
            }
        }
        item {
            Spacer(modifier = Modifier.height(4.dp))
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = Color(0xFF0F1521),
                border = BorderStroke(1.dp, Color(0xFF26354D)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = null,
                            tint = MaaSEmerald,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "QUICK PORT TO CLOUDFLARE ROUTE",
                            color = MaaSWhite,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            letterSpacing = 1.sp
                        )
                    }
                    Text(
                        text = "Forward any arbitrary localhost port from Ubuntu with an instant tunnel",
                        color = MaaSTextDim,
                        fontSize = 11.sp
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = mapPortInput,
                            onValueChange = { mapPortInput = it.filter { c -> c.isDigit() } },
                            placeholder = { Text("Port e.g. 5000", color = MaaSTextDim, fontSize = 11.sp) },
                            modifier = Modifier.weight(0.45f),
                            shape = RoundedCornerShape(6.dp),
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = MaaSEmerald,
                                unfocusedBorderColor = Color(0xFF24334A),
                                focusedTextColor = MaaSWhite,
                                unfocusedTextColor = MaaSWhite
                            )
                        )
                        OutlinedTextField(
                            value = mapNameInput,
                            onValueChange = { mapNameInput = it },
                            placeholder = { Text("Name (optional)", color = MaaSTextDim, fontSize = 11.sp) },
                            modifier = Modifier.weight(0.55f),
                            shape = RoundedCornerShape(6.dp),
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = MaaSEmerald,
                                unfocusedBorderColor = Color(0xFF24334A),
                                focusedTextColor = MaaSWhite,
                                unfocusedTextColor = MaaSWhite
                            )
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))

                    Button(
                        onClick = {
                            val portInt = mapPortInput.toIntOrNull()
                            if (portInt != null && portInt in 1..65535) {
                                viewModel.addPortToServicesAndTunnel(portInt, mapNameInput.ifBlank { null })
                                Toast.makeText(context, "Domain route created for :$portInt", Toast.LENGTH_SHORT).show()
                                mapPortInput = ""
                                mapNameInput = ""
                            } else {
                                Toast.makeText(context, "Enter a valid port number", Toast.LENGTH_SHORT).show()
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = MaaSEmerald),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "+ Create Route & Start Ingress",
                            color = Color(0xFF000000),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }
            }
        }
    }

    celebrationUrl?.let { url ->
        val effectivePort = if (isCustomPortSelected) {
            customPortInput.toIntOrNull() ?: 8080
        } else {
            selectedPort
        }
        val targetService = services.find { it.port == effectivePort }
        DeploymentSuccessDialog(
            url = url,
            port = effectivePort,
            serviceName = targetService?.name,
            onDismiss = {celebrationUrl = null}
        )
    }
}

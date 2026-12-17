package com.wiperspace.maas.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import com.wiperspace.maas.model.ServiceItem
import com.wiperspace.maas.model.ServiceStatus
import com.wiperspace.maas.ui.theme.MaaSGreen
import com.wiperspace.maas.ui.theme.MaaSSurface
import com.wiperspace.maas.ui.theme.MaaSSurfaceBorder
import com.wiperspace.maas.ui.theme.MaaSTextDim
import com.wiperspace.maas.ui.theme.MaaSTextMuted
import com.wiperspace.maas.ui.theme.MaaSWhite

@Composable
fun ServiceCard(
    service: ServiceItem,
    isTunneled: Boolean = false,
    tunnelUrl: String? = null,
    isTunnelConnecting: Boolean = false,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onRestart: () -> Unit,
    onDelete: () -> Unit = {},
    onUpdate: ((name: String, description: String, port: Int, domain: String?) -> Unit)? = null,
    onStartQuickTunnel: () -> Unit = {},
    onConfigureCustomDomain: () -> Unit = {},
    onDisconnectTunnel: () -> Unit = {},
    onForwardToCloudflare: () -> Unit = onConfigureCustomDomain,
    onManageFiles: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val isOnline = service.status == ServiceStatus.ONLINE
    var showEditDialog by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }

    var editName by remember(service.name) { mutableStateOf(service.name) }
    var editDescription by remember(service.description) { mutableStateOf(service.description) }
    var editPort by remember(service.port) { mutableStateOf(service.port.toString()) }
    var editDomain by remember(service.domain) { mutableStateOf(service.domain ?: "") }

    val textFieldColors = OutlinedTextFieldDefaults.colors(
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
                    text = "Modify Service Workload",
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
                        colors = textFieldColors,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = editDescription,
                        onValueChange = { editDescription = it },
                        label = { Text("Task / Command / Description", color = MaaSTextDim) },
                        singleLine = true,
                        colors = textFieldColors,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = editPort,
                        onValueChange = { editPort = it },
                        label = { Text("Port (e.g. 8000)", color = MaaSTextDim) },
                        singleLine = true,
                        colors = textFieldColors,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = editDomain,
                        onValueChange = { editDomain = it },
                        label = { Text("Custom Domain / Route", color = MaaSTextDim) },
                        singleLine = true,
                        colors = textFieldColors,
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

    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = {
                Text(
                    text = "Delete Workload",
                    color = MaaSWhite,
                    fontWeight = FontWeight.Bold,
                    fontSize = 17.sp
                )
            },
            text = {
                Text(
                    text = "Are you sure you want to delete '${service.name}'? Its port mapping (:${service.port}) and runtime configurations will be removed.",
                    color = MaaSTextDim,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteDialog = false
                        onDelete()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEF4444), contentColor = Color.White),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text("Delete", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = false }) {
                    Text("Cancel", color = MaaSTextDim)
                }
            },
            containerColor = Color(0xFF11161D),
            shape = RoundedCornerShape(16.dp)
        )
    }

    val isDirectlyTunneled = isTunneled && !tunnelUrl.isNullOrBlank()
    val isQuickActive = isDirectlyTunneled && (tunnelUrl?.contains("trycloudflare.com") == true)
    val isCustomActive = isDirectlyTunneled && !isQuickActive

    var userChosenMode by remember(isTunneled, isTunnelConnecting, tunnelUrl) {
        mutableStateOf<String?>(null)
    }

    val activeTab: String = userChosenMode ?: when {
        isTunnelConnecting -> "quick"
        isQuickActive -> "quick"
        isCustomActive -> "custom"
        else -> "local"
    }

    val effectiveUrl = when (activeTab) {
        "quick" -> {
            if (isQuickActive) tunnelUrl!!
            else "http://localhost:${service.port}"
        }
        "custom" -> {
            if (isCustomActive) tunnelUrl!!
            else if (!service.domain.isNullOrBlank()) "https://${service.domain}"
            else "http://localhost:${service.port}"
        }
        else -> "http://localhost:${service.port}"
    }

    val displayUrl = when (activeTab) {
        "quick" -> {
            if (isQuickActive) {
                tunnelUrl!!.removePrefix("https://").removePrefix("http://")
            } else if (isTunnelConnecting && !tunnelUrl.isNullOrBlank()) {
                "${tunnelUrl.removePrefix("https://").removePrefix("http://")} (DNS pending)"
            } else if (isTunnelConnecting || userChosenMode == "quick") {
                "Allocating Cloudflare edge route..."
            } else {
                "${service.name}.trycloudflare.com (Tap to start)"
            }
        }
        "custom" -> {
            if (isCustomActive) {
                tunnelUrl!!.removePrefix("https://").removePrefix("http://")
            } else if (!service.domain.isNullOrBlank()) {
                service.domain
            } else {
                "No domain bound (tap Custom Domain)"
            }
        }
        else -> "localhost:${service.port}"
    }

    val openServiceTarget: () -> Unit = {
        if (activeTab == "quick" && isTunnelConnecting && !isQuickActive) {
            Toast.makeText(
                context,
                "Waiting for Cloudflare DNS to propagate — do not restart tunnel",
                Toast.LENGTH_SHORT
            ).show()
        } else {
            openUrlOrCopyFallback(context, effectiveUrl, "Copied URL: $effectiveUrl")
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaaSSurface)
            .border(1.dp, MaaSSurfaceBorder, RoundedCornerShape(16.dp))
            .padding(16.dp)
    ) {
        Column {
            // Top Row: Status Dot + Name on Left, Status Badge Text on Right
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
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(if (isOnline) MaaSGreen else MaaSTextDim)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = service.name,
                        color = MaaSWhite,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Icon(
                        imageVector = Icons.Default.Edit,
                        contentDescription = "Edit Workload",
                        tint = MaaSTextDim,
                        modifier = Modifier
                            .size(15.dp)
                            .clickable { showEditDialog = true }
                    )
                }

                Text(
                    text = if (isOnline) "Running" else "Stopped",
                    color = if (isOnline) MaaSGreen else MaaSTextDim,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = "${service.type.displayName}  •  Port: ${service.port}",
                color = MaaSTextMuted,
                fontSize = 13.sp,
                fontFamily = FontFamily.Default
            )

            Spacer(modifier = Modifier.height(10.dp))

            // Ingress & Public Access Section
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFF0C1017))
                    .border(1.dp, Color(0xFF1B2433), RoundedCornerShape(12.dp))
                    .padding(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Public,
                            contentDescription = null,
                            tint = MaaSTextDim,
                            modifier = Modifier.size(12.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = "INGRESS & ACCESS",
                            color = MaaSTextDim,
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.5.sp
                        )
                    }

                    when {
                        isTunnelConnecting || (userChosenMode == "quick" && !isQuickActive) -> {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(10.dp),
                                    strokeWidth = 1.5.dp,
                                    color = Color(0xFFF59E0B)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = if (!tunnelUrl.isNullOrBlank()) "Waiting for DNS..." else "Connecting Edge...",
                                    color = Color(0xFFF59E0B),
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                        activeTab == "quick" && isQuickActive -> {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(Color(0xFF22C55E).copy(alpha = 0.15f))
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = "Quick Tunnel Active",
                                    color = Color(0xFF22C55E),
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                        activeTab == "custom" && (isCustomActive || !service.domain.isNullOrBlank()) -> {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(Color(0xFF38BDF8).copy(alpha = 0.15f))
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = if (isCustomActive) "Custom Domain Live" else "Custom Domain Bound",
                                    color = Color(0xFF38BDF8),
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                        else -> {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(Color(0xFF64748B).copy(alpha = 0.15f))
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = "Localhost",
                                    color = Color(0xFF94A3B8),
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    IngressOptionChip(
                        title = "Quick Tunnel",
                        isSelected = activeTab == "quick",
                        activeColor = Color(0xFF22C55E),
                        modifier = Modifier.weight(1.1f),
                        onClick = {
                            userChosenMode = "quick"
                            onStartQuickTunnel()
                        }
                    )

                    IngressOptionChip(
                        title = "Custom Domain",
                        isSelected = activeTab == "custom",
                        activeColor = Color(0xFF38BDF8),
                        modifier = Modifier.weight(1.2f),
                        onClick = {
                            userChosenMode = "custom"
                            onConfigureCustomDomain()
                        }
                    )

                    IngressOptionChip(
                        title = "Local",
                        isSelected = activeTab == "local",
                        activeColor = Color(0xFF94A3B8),
                        modifier = Modifier.weight(0.85f),
                        onClick = {
                            userChosenMode = "local"
                            onDisconnectTunnel()
                        }
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xFF070A0E))
                        .border(1.dp, Color(0xFF161E2A), RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f, fill = false),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = when (activeTab) {
                                "quick", "custom" -> Icons.Default.Public
                                else -> Icons.Default.Link
                            },
                            contentDescription = null,
                            tint = when (activeTab) {
                                "quick" -> Color(0xFF22C55E)
                                "custom" -> Color(0xFF38BDF8)
                                else -> MaaSTextDim
                            },
                            modifier = Modifier.size(13.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = displayUrl,
                            color = if (activeTab != "local") MaaSWhite else MaaSTextDim,
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (activeTab == "custom") {
                            Icon(
                                imageVector = Icons.Default.Settings,
                                contentDescription = "Manage Custom Domain",
                                tint = Color(0xFF38BDF8),
                                modifier = Modifier
                                    .size(16.dp)
                                    .clickable { onConfigureCustomDomain() }
                            )
                        }

                        Icon(
                            imageVector = Icons.Default.ContentCopy,
                            contentDescription = "Copy URL",
                            tint = MaaSTextDim,
                            modifier = Modifier
                                .size(15.dp)
                                .clickable {
                                    copyUrlToClipboard(context, effectiveUrl, "Copied: $effectiveUrl")
                                }
                        )

                        Icon(
                            imageVector = Icons.Default.OpenInNew,
                            contentDescription = "Open in Browser",
                            tint = MaaSTextDim,
                            modifier = Modifier
                                .size(15.dp)
                                .clickable { openServiceTarget() }
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            if (isOnline) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ServiceSquareActionButton(
                            icon = Icons.Default.Folder,
                            contentDescription = "Files",
                            onClick = { onManageFiles?.invoke() }
                        )

                        ServiceSquareActionButton(
                            icon = Icons.Default.Refresh,
                            contentDescription = "Restart",
                            onClick = onRestart
                        )

                        ServiceSquareActionButton(
                            icon = Icons.Default.Stop,
                            contentDescription = "Stop",
                            onClick = onStop
                        )

                        ServiceSquareActionButton(
                            icon = Icons.Default.OpenInNew,
                            contentDescription = "Open in Browser",
                            onClick = openServiceTarget
                        )
                    }

                    ServiceSquareActionButton(
                        icon = Icons.Default.Edit,
                        contentDescription = "Edit Workload",
                        tint = MaaSGreen,
                        onClick = { showEditDialog = true }
                    )

                    ServiceSquareActionButton(
                        icon = Icons.Default.Delete,
                        contentDescription = "Delete Workload",
                        tint = Color(0xFFEF4444),
                        onClick = { showDeleteDialog = true }
                    )
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ServiceSquareActionButton(
                            icon = Icons.Default.Edit,
                            contentDescription = "Edit Workload",
                            tint = MaaSGreen,
                            onClick = { showEditDialog = true }
                        )

                        ServiceSquareActionButton(
                            icon = Icons.Default.Delete,
                            contentDescription = "Delete Workload",
                            tint = Color(0xFFEF4444),
                            onClick = { showDeleteDialog = true }
                        )
                    }

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50.dp))
                            .border(1.dp, MaaSGreen, RoundedCornerShape(50.dp))
                            .clickable { onStart() }
                            .padding(horizontal = 24.dp, vertical = 7.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Start",
                            color = MaaSGreen,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

private fun copyUrlToClipboard(context: Context, url: String, toastMessage: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText("Service URL", url))
    Toast.makeText(context, toastMessage, Toast.LENGTH_SHORT).show()
}

private fun openUrlOrCopyFallback(context: Context, url: String, fallbackToast: String) {
    try {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
        context.startActivity(intent)
    } catch (_: Exception) {
        copyUrlToClipboard(context, url, fallbackToast)
    }
}

@Composable
private fun ServiceSquareActionButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    tint: Color = MaaSWhite,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(42.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF19212C))
            .border(1.dp, Color(0xFF243040), RoundedCornerShape(10.dp))
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun IngressOptionChip(
    title: String,
    isSelected: Boolean,
    activeColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (isSelected) activeColor.copy(alpha = 0.16f) else Color(0xFF141A23))
            .border(
                1.dp,
                if (isSelected) activeColor else Color(0xFF222C3C),
                RoundedCornerShape(8.dp)
            )
            .clickable { onClick() }
            .padding(vertical = 7.dp, horizontal = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = title,
            color = if (isSelected) activeColor else MaaSTextDim,
            fontSize = 11.sp,
            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

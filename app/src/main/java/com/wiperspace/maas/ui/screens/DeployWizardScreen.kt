package com.wiperspace.maas.ui.screens

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wiperspace.maas.R
import com.wiperspace.maas.model.ServiceType
import com.wiperspace.maas.ui.theme.MaaSBackground
import com.wiperspace.maas.ui.theme.MaaSGreen
import com.wiperspace.maas.ui.theme.MaaSSurface
import com.wiperspace.maas.ui.theme.MaaSSurfaceBorder
import com.wiperspace.maas.ui.theme.MaaSTextDim
import com.wiperspace.maas.ui.theme.MaaSTextMuted
import com.wiperspace.maas.ui.theme.MaaSWhite
import com.wiperspace.maas.viewmodel.MaaSViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

data class TemplateItem(
    val type: ServiceType,
    val title: String,
    val subtitle: String,
    val defaultPort: String,
    val isCellixIcon: Boolean = false,
    val icon: ImageVector? = null
)

@Composable
fun DeployWizardScreen(
    viewModel: MaaSViewModel,
    onDeploymentFinished: () -> Unit,
    onCancel: () -> Unit = onDeploymentFinished
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var selectedType by remember { mutableStateOf(ServiceType.PHP_APP) }
    var projectName by remember { mutableStateOf("my-saas-app") }
    var port by remember { mutableStateOf("8000") }
    var domain by remember { mutableStateOf("my-saas-app.trycloudflare.com") }
    var enableTunnel by remember { mutableStateOf(true) }
    var ingressMode by remember { mutableStateOf("quick") } // "quick", "custom", "local"
    var uploadedFileName by remember { mutableStateOf<String?>(null) }
    var customCodeInput by remember { mutableStateOf("") }
    var isDeploying by remember { mutableStateOf(false) }
    var deploymentStep by remember { mutableStateOf("") }
    var isDone by remember { mutableStateOf(false) }

    val siteDir = remember(projectName) {
        File(viewModel.storageManager.sitesDir, projectName)
    }

    val zipLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let {
            val count = viewModel.extractZipToFolder(it, siteDir, context)
            if (count > 0) {
                uploadedFileName = "Extracted archive ($count files)"
                Toast.makeText(
                    context,
                    "Unpacked $count files into Termux: ~/sites/$projectName",
                    Toast.LENGTH_SHORT
                ).show()
            } else {
                Toast.makeText(context, "Could not extract ZIP", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val fileLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let {
            val fname = viewModel.copyFileToFolder(it, siteDir, context)
            if (fname != null) {
                uploadedFileName = fname
                Toast.makeText(context, "Uploaded $fname into Termux: ~/sites/$projectName/", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val templates = listOf(
        TemplateItem(
            type = ServiceType.PHP_APP,
            title = "PHP 8 + MariaDB",
            subtitle = "PHP 8.2 - SQL - FullStack",
            defaultPort = "8000",
            isCellixIcon = true
        ),
        TemplateItem(
            type = ServiceType.STATIC_WEB,
            title = "Static Web",
            subtitle = "HTML - CSS - CDN",
            defaultPort = "3000",
            icon = Icons.Default.Public
        ),
        TemplateItem(
            type = ServiceType.NODE_API,
            title = "Node.js API",
            subtitle = "Express - REST - JSON",
            defaultPort = "4000",
            icon = Icons.Default.Code
        ),
        TemplateItem(
            type = ServiceType.PYTHON_WORKER,
            title = "Python",
            subtitle = "FastAPI - Flask - Script",
            defaultPort = "5000",
            icon = Icons.Default.Terminal
        )
    )

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = MaaSGreen,
        unfocusedBorderColor = Color(0xFF1E2838),
        focusedContainerColor = Color(0xFF151D28),
        unfocusedContainerColor = Color(0xFF151D28),
        focusedTextColor = MaaSWhite,
        unfocusedTextColor = MaaSWhite
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaaSBackground)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Text(
            text = "Deploy New Workload",
            color = MaaSWhite,
            fontSize = 28.sp,
            fontWeight = FontWeight.Bold
        )

        Spacer(modifier = Modifier.height(4.dp))

        Text(
            text = "Pick a template and launch.",
            color = MaaSTextMuted,
            fontSize = 14.sp
        )
        Spacer(modifier = Modifier.height(20.dp))

        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            templates.chunked(2).forEach { rowTemplates ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    rowTemplates.forEach { template ->
                        val isSelected = selectedType == template.type
                        val cardBg = if (isSelected) Color(0xFF102E20) else MaaSSurface
                        val cardBorder = if (isSelected) MaaSGreen else MaaSSurfaceBorder
                        val borderWidth = if (isSelected) 2.dp else 1.dp

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(125.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(cardBg)
                                .border(borderWidth, cardBorder, RoundedCornerShape(16.dp))
                                .clickable {
                                    selectedType = template.type
                                    port = template.defaultPort
                                }
                                .padding(14.dp)
                        ) {
                            Column(
                                modifier = Modifier.fillMaxSize(),
                                verticalArrangement = Arrangement.SpaceBetween
                            ) {
                                if (template.isCellixIcon) {
                                    Image(
                                        painter = painterResource(id = R.drawable.ic_cellix_mark),
                                        contentDescription = null,
                                        modifier = Modifier.size(28.dp)
                                    )
                                } else {
                                    Icon(
                                        imageVector = template.icon ?: Icons.Default.Code,
                                        contentDescription = null,
                                        tint = if (isSelected) MaaSGreen else MaaSTextMuted,
                                        modifier = Modifier.size(24.dp)
                                    )
                                }

                                Column {
                                    Text(
                                        text = template.title,
                                        color = MaaSWhite,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = template.subtitle,
                                        color = if (isSelected) Color(0xFF86EFAC) else MaaSTextDim,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(20.dp))

        // Configuration Card
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(MaaSSurface)
                .border(1.dp, MaaSSurfaceBorder, RoundedCornerShape(18.dp))
                .padding(16.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Column {
                    Text(text = "App name", color = MaaSTextDim, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    Spacer(modifier = Modifier.height(6.dp))
                    OutlinedTextField(
                        value = projectName,
                        onValueChange = { projectName = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = fieldColors,
                        singleLine = true,
                        textStyle = androidx.compose.ui.text.TextStyle(fontSize = 14.sp)
                    )
                }

                Column {
                    Text(text = "Port", color = MaaSTextDim, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    Spacer(modifier = Modifier.height(6.dp))
                    OutlinedTextField(
                        value = port,
                        onValueChange = { port = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = fieldColors,
                        singleLine = true,
                        textStyle = androidx.compose.ui.text.TextStyle(fontSize = 14.sp)
                    )
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF0C1017))
                        .border(1.dp, Color(0xFF1B2433), RoundedCornerShape(12.dp))
                        .padding(10.dp)
                ) {
                    Text(
                        text = "INGRESS & ACCESS",
                        color = MaaSTextDim,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.5.sp
                    )
                    Spacer(modifier = Modifier.height(8.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (ingressMode == "quick") Color(0xFF22C55E).copy(alpha = 0.16f) else Color(0xFF141A23))
                                .border(1.dp, if (ingressMode == "quick") Color(0xFF22C55E) else Color(0xFF222C3C), RoundedCornerShape(8.dp))
                                .clickable {
                                    ingressMode = "quick"
                                    enableTunnel = true
                                    val safeName = projectName.lowercase().filter { it.isLetterOrDigit() || it == '-' }.ifBlank { "app" }
                                    domain = "$safeName.trycloudflare.com"
                                }
                                .padding(vertical = 7.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Quick Tunnel",
                                color = if (ingressMode == "quick") Color(0xFF22C55E) else MaaSTextDim,
                                fontSize = 11.sp,
                                fontWeight = if (ingressMode == "quick") FontWeight.Bold else FontWeight.Medium
                            )
                        }
                        Box(
                            modifier = Modifier
                                .weight(1.1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (ingressMode == "custom") Color(0xFF38BDF8).copy(alpha = 0.16f) else Color(0xFF141A23))
                                .border(1.dp, if (ingressMode == "custom") Color(0xFF38BDF8) else Color(0xFF222C3C), RoundedCornerShape(8.dp))
                                .clickable {
                                    ingressMode = "custom"
                                    enableTunnel = true
                                    val safeName = projectName.lowercase().filter { it.isLetterOrDigit() || it == '-' }.ifBlank { "app" }
                                    domain = "$safeName.cellix.cloud"
                                }
                                .padding(vertical = 7.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Custom Domain",
                                color = if (ingressMode == "custom") Color(0xFF38BDF8) else MaaSTextDim,
                                fontSize = 11.sp,
                                fontWeight = if (ingressMode == "custom") FontWeight.Bold else FontWeight.Medium
                            )
                        }
                        Box(
                            modifier = Modifier
                                .weight(0.9f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (ingressMode == "local") Color(0xFF94A3B8).copy(alpha = 0.16f) else Color(0xFF141A23))
                                .border(1.dp, if (ingressMode == "local") Color(0xFF94A3B8) else Color(0xFF222C3C), RoundedCornerShape(8.dp))
                                .clickable {
                                    ingressMode = "local"
                                    enableTunnel = false
                                    domain = "localhost:$port"
                                }
                                .padding(vertical = 7.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Local",
                                color = if (ingressMode == "local") Color(0xFF94A3B8) else MaaSTextDim,
                                fontSize = 11.sp,
                                fontWeight = if (ingressMode == "local") FontWeight.Bold else FontWeight.Medium
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    if (ingressMode == "custom") {
                        Text(text = "Custom Domain / FQDN", color = MaaSTextDim, fontSize = 11.sp)
                        Spacer(modifier = Modifier.height(4.dp))
                        OutlinedTextField(
                            value = domain,
                            onValueChange = { domain = it },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp),
                            shape = RoundedCornerShape(8.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = Color(0xFF38BDF8),
                                unfocusedBorderColor = Color(0xFF1E2838),
                                focusedContainerColor = Color(0xFF151D28),
                                unfocusedContainerColor = Color(0xFF151D28),
                                focusedTextColor = MaaSWhite,
                                unfocusedTextColor = MaaSWhite
                            ),
                            singleLine = true,
                            textStyle = androidx.compose.ui.text.TextStyle(fontSize = 13.sp, fontFamily = FontFamily.Monospace)
                        )
                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color(0xFF070A0E))
                                .border(1.dp, Color(0xFF161E2A), RoundedCornerShape(8.dp))
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (ingressMode == "quick") Icons.Default.Public else Icons.Default.Link,
                                contentDescription = null,
                                tint = if (ingressMode == "quick") Color(0xFF22C55E) else MaaSTextDim,
                                modifier = Modifier.size(13.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            val safeName = projectName.lowercase().filter { it.isLetterOrDigit() || it == '-' }.ifBlank { "app" }
                            Text(
                                text = if (ingressMode == "quick") "https://$safeName.trycloudflare.com (Auto edge route)" else "http://localhost:$port",
                                color = if (ingressMode == "quick") MaaSWhite else MaaSTextDim,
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

        Spacer(modifier = Modifier.height(14.dp))

        // Upload Files Row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0xFF0F1520))
                .border(1.dp, Color(0xFF1B2638), RoundedCornerShape(10.dp))
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Default.Folder,
                    contentDescription = null,
                    tint = MaaSTextMuted,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = uploadedFileName ?: "Optional: Upload website or code files",
                    color = if (uploadedFileName != null) MaaSGreen else MaaSTextDim,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color(0xFF192230))
                        .clickable { zipLauncher.launch("application/zip") }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text("ZIP", color = MaaSWhite, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color(0xFF192230))
                        .clickable { fileLauncher.launch("*/*") }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text("File", color = MaaSWhite, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        AnimatedVisibility(visible = isDeploying || isDone) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFF111E17))
                    .border(1.dp, MaaSGreen.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                    .padding(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (isDone) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = null,
                            tint = MaaSGreen,
                            modifier = Modifier.size(16.dp)
                        )
                    } else {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            color = MaaSGreen,
                            strokeWidth = 2.dp
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = deploymentStep,
                        color = MaaSWhite,
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        Button(
            onClick = {
                if (isDeploying) return@Button
                isDeploying = true
                isDone = false

                scope.launch {
                    deploymentStep = "Initializing runtime template..."
                    delay(400)
                    deploymentStep = "Binding port :$port..."
                    delay(400)
                    val portNum = port.toIntOrNull() ?: 8000
                    viewModel.deployService(
                        name = projectName,
                        type = selectedType,
                        port = portNum,
                        domain = domain,
                        isPublicTunnel = enableTunnel,
                        customCode = if (customCodeInput.isNotBlank()) customCodeInput else null
                    )
                    deploymentStep = "Workload ONLINE on Cloud Node"
                    isDone = true
                    isDeploying = false
                    delay(800)
                    onDeploymentFinished()
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
            shape = RoundedCornerShape(50.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaaSGreen,
                contentColor = Color(0xFF000000)
            ),
            enabled = !isDeploying && projectName.isNotBlank()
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
                    text = if (isDeploying) "Deploying..." else "Deploy to Cloud Node",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        Spacer(modifier = Modifier.height(24.dp))
    }
}

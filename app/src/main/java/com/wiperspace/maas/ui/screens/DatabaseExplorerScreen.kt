package com.wiperspace.maas.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Cached
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Power
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wiperspace.maas.ui.theme.MaaSCrimson
import com.wiperspace.maas.ui.theme.MaaSEmerald
import com.wiperspace.maas.ui.theme.MaaSGreen
import com.wiperspace.maas.ui.theme.MaaSSurface
import com.wiperspace.maas.ui.theme.MaaSSurfaceBorder
import com.wiperspace.maas.ui.theme.MaaSSurfaceCard
import com.wiperspace.maas.ui.theme.MaaSTextDim
import com.wiperspace.maas.ui.theme.MaaSTextMuted
import com.wiperspace.maas.ui.theme.MaaSWhite
import com.wiperspace.maas.viewmodel.MaaSViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.net.Socket
import java.util.Locale

@Composable
fun DatabaseExplorerScreen(viewModel: MaaSViewModel) {
    var selectedTab by remember { mutableIntStateOf(0) }
    val tabs = listOf("SQLite", "Redis KV", "API Access")

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
    ) {
        Text(
            text = "Database Management",
            color = MaaSWhite,
            fontSize = 20.sp,
            fontWeight = FontWeight.ExtraBold
        )
        Text(
            text = "SQL, Key-Value, and remote API access",
            color = MaaSTextMuted,
            fontSize = 11.sp
        )
        Spacer(modifier = Modifier.height(14.dp))

        DatabaseConnectionCard(
            selectedTab = selectedTab,
            viewModel = viewModel
        )

        Spacer(modifier = Modifier.height(14.dp))

        TabRow(
            selectedTabIndex = selectedTab,
            containerColor = MaaSSurface,
            contentColor = MaaSWhite,
            indicator = { tabPositions ->
                TabRowDefaults.SecondaryIndicator(
                    modifier = Modifier.tabIndicatorOffset(tabPositions[selectedTab]),
                    color = MaaSGreen
                )
            },
            divider = {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(MaaSSurfaceBorder)
                )
            }
        ) {
            tabs.forEachIndexed { index, title ->
                Tab(
                    selected = selectedTab == index,
                    onClick = { selectedTab = index },
                    text = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = when (index) {
                                    0 -> Icons.Default.Storage
                                    1 -> Icons.Default.Cached
                                    else -> Icons.Default.Key
                                },
                                contentDescription = null,
                                tint = if (selectedTab == index) MaaSGreen else MaaSTextDim,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = title,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                color = if (selectedTab == index) MaaSWhite else MaaSTextDim
                            )
                        }
                    }
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        when (selectedTab) {
            0 -> SqlExplorerTab(viewModel)
            1 -> RedisExplorerTab(viewModel)
            2 -> ApiAccessTab(viewModel)
        }
    }
}

@Composable
private fun DatabaseConnectionCard(
    selectedTab: Int,
    viewModel: MaaSViewModel
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("cellix_db_config", Context.MODE_PRIVATE) }

    var sqlHost by remember { mutableStateOf(prefs.getString("sql_host", "127.0.0.1") ?: "127.0.0.1") }
    var sqlPort by remember { mutableStateOf(prefs.getString("sql_port", "3306") ?: "3306") }
    var sqlUser by remember { mutableStateOf(prefs.getString("sql_user", "root") ?: "root") }
    var sqlPass by remember { mutableStateOf(prefs.getString("sql_pass", "") ?: "") }
    var sqlDb by remember { mutableStateOf(prefs.getString("sql_db", "cellix_cloud") ?: "cellix_cloud") }

    var redisHost by remember { mutableStateOf(prefs.getString("redis_host", "127.0.0.1") ?: "127.0.0.1") }
    var redisPort by remember { mutableStateOf(prefs.getString("redis_port", "6379") ?: "6379") }
    var redisPass by remember { mutableStateOf(prefs.getString("redis_pass", "") ?: "") }
    var sqlitePath by remember { mutableStateOf(prefs.getString("sqlite_path", "main.db") ?: "main.db") }

    var isTesting by remember { mutableStateOf(false) }
    var connectionStatus by remember { mutableStateOf<Boolean?>(null) }
    var latencyMs by remember { mutableStateOf(0.0) }
    var showPassword by remember { mutableStateOf(false) }
    var showDetails by remember { mutableStateOf(true) }
    var showEditCredsDialog by remember { mutableStateOf(false) }

    var tempHost by remember { mutableStateOf("") }
    var tempPort by remember { mutableStateOf("") }
    var tempUser by remember { mutableStateOf("") }
    var tempPass by remember { mutableStateOf("") }
    var tempDb by remember { mutableStateOf("") }

    val dbEngineName = when (selectedTab) {
        0 -> "SQLite v3 (Local PRoot)"
        1 -> "Redis 7.2 KV Engine"
        else -> "MariaDB / MySQL Server"
    }

    val currentHost = when (selectedTab) {
        0 -> "localhost"
        1 -> redisHost
        else -> sqlHost
    }
    val currentPort = when (selectedTab) {
        0 -> "Local File"
        1 -> redisPort
        else -> sqlPort
    }
    val currentUser = when (selectedTab) {
        0 -> "sqlite"
        1 -> if (redisPass.isNotBlank()) "auth-token" else "default"
        else -> sqlUser
    }
    val currentPass = when (selectedTab) {
        0 -> ""
        1 -> redisPass
        else -> sqlPass
    }
    val currentDatabase = when (selectedTab) {
        0 -> sqlitePath
        1 -> "db0"
        else -> sqlDb
    }

    val connectionUri = when (selectedTab) {
        0 -> "sqlite:///data/data/com.wiperspace.maas/databases/$sqlitePath"
        1 -> if (redisPass.isNotBlank()) "redis://:$redisPass@$redisHost:$redisPort" else "redis://$redisHost:$redisPort"
        else -> if (sqlPass.isNotBlank()) "mysql://$sqlUser:$sqlPass@$sqlHost:$sqlPort/$sqlDb" else "mysql://$sqlUser@$sqlHost:$sqlPort/$sqlDb"
    }

    val dialogFieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = MaaSGreen,
        unfocusedBorderColor = Color(0xFF263345),
        focusedTextColor = MaaSWhite,
        unfocusedTextColor = MaaSWhite
    )

    if (showEditCredsDialog) {
        AlertDialog(
            onDismissRequest = { showEditCredsDialog = false },
            title = {
                Text(
                    text = "Configure $dbEngineName Credentials",
                    color = MaaSWhite,
                    fontWeight = FontWeight.Bold,
                    fontSize = 17.sp
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (selectedTab != 0) {
                        OutlinedTextField(
                            value = tempHost,
                            onValueChange = { tempHost = it },
                            label = { Text("Host / IP", color = MaaSTextDim) },
                            singleLine = true,
                            colors = dialogFieldColors,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = tempPort,
                            onValueChange = { tempPort = it },
                            label = { Text("Port", color = MaaSTextDim) },
                            singleLine = true,
                            colors = dialogFieldColors,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    if (selectedTab == 2) {
                        OutlinedTextField(
                            value = tempUser,
                            onValueChange = { tempUser = it },
                            label = { Text("Username", color = MaaSTextDim) },
                            singleLine = true,
                            colors = dialogFieldColors,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    if (selectedTab != 0) {
                        OutlinedTextField(
                            value = tempPass,
                            onValueChange = { tempPass = it },
                            label = { Text("Password", color = MaaSTextDim) },
                            singleLine = true,
                            colors = dialogFieldColors,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    OutlinedTextField(
                        value = tempDb,
                        onValueChange = { tempDb = it },
                        label = { Text(if (selectedTab == 0) "SQLite Database File" else "Database Name", color = MaaSTextDim) },
                        singleLine = true,
                        colors = dialogFieldColors,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val editor = prefs.edit()
                        when (selectedTab) {
                            0 -> {
                                val db = tempDb.trim().ifBlank { "main.db" }
                                sqlitePath = db
                                editor.putString("sqlite_path", db)
                            }
                            1 -> {
                                redisHost = tempHost.trim().ifBlank { "127.0.0.1" }
                                redisPort = tempPort.trim().ifBlank { "6379" }
                                redisPass = tempPass.trim()
                                editor.putString("redis_host", redisHost)
                                editor.putString("redis_port", redisPort)
                                editor.putString("redis_pass", redisPass)
                            }
                            else -> {
                                sqlHost = tempHost.trim().ifBlank { "127.0.0.1" }
                                sqlPort = tempPort.trim().ifBlank { "3306" }
                                sqlUser = tempUser.trim().ifBlank { "root" }
                                sqlPass = tempPass.trim()
                                sqlDb = tempDb.trim().ifBlank { "cellix_cloud" }
                                editor.putString("sql_host", sqlHost)
                                editor.putString("sql_port", sqlPort)
                                editor.putString("sql_user", sqlUser)
                                editor.putString("sql_pass", sqlPass)
                                editor.putString("sql_db", sqlDb)
                            }
                        }
                        editor.apply()
                        showEditCredsDialog = false
                        connectionStatus = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaaSGreen, contentColor = Color.Black),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text("Save Credentials", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showEditCredsDialog = false }) {
                    Text("Cancel", color = MaaSTextDim)
                }
            },
            containerColor = Color(0xFF11161D),
            shape = RoundedCornerShape(16.dp)
        )
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFF101620))
            .border(1.dp, Color(0xFF1E2838), RoundedCornerShape(14.dp))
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
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(RoundedCornerShape(50.dp))
                            .background(
                                when (connectionStatus) {
                                    true -> MaaSGreen
                                    false -> Color(0xFFEF4444)
                                    null -> Color(0xFFEAB308)
                                }
                            )
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text(
                            text = dbEngineName,
                            color = MaaSWhite,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = when (connectionStatus) {
                                true -> "Connected • ${String.format(Locale.US, "%.1f", latencyMs)} ms Latency"
                                false -> "Connection failed • Check service"
                                null -> "Status unverified • Click Connect"
                            },
                            color = when (connectionStatus) {
                                true -> MaaSGreen
                                false -> Color(0xFFEF4444)
                                null -> MaaSTextDim
                            },
                            fontSize = 11.sp
                        )
                    }
                }

                Button(
                    onClick = {
                        isTesting = true
                        coroutineScope.launch(Dispatchers.IO) {
                            val startTime = System.currentTimeMillis()
                            val ok = if (selectedTab == 0) {
                                try {
                                    viewModel.executeSql("SELECT 1;")
                                    true
                                } catch (_: Exception) {
                                    false
                                }
                            } else {
                                val targetHost = if (selectedTab == 1) redisHost else sqlHost
                                val targetPort = (if (selectedTab == 1) redisPort else sqlPort).toIntOrNull()
                                    ?: if (selectedTab == 1) 6379 else 3306
                                try {
                                    Socket().use { s ->
                                        s.connect(InetSocketAddress(targetHost, targetPort), 1200)
                                        true
                                    }
                                } catch (_: Exception) {
                                    false
                                }
                            }
                            val elapsed = (System.currentTimeMillis() - startTime).coerceAtLeast(1)
                            withContext(Dispatchers.Main) {
                                isTesting = false
                                connectionStatus = ok
                                latencyMs = elapsed.toDouble()
                                if (ok) {
                                    Toast.makeText(context, "$dbEngineName is online! Latency: ${elapsed}ms", Toast.LENGTH_SHORT).show()
                                } else {
                                    Toast.makeText(
                                        context,
                                        "Could not connect to $currentHost:$currentPort. Check service status.",
                                        Toast.LENGTH_LONG
                                    ).show()
                                }
                            }
                        }
                    },
                    shape = RoundedCornerShape(50.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (connectionStatus == true) Color(0xFF132B1F) else MaaSGreen,
                        contentColor = if (connectionStatus == true) MaaSGreen else Color.Black
                    ),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp)
                ) {
                    if (isTesting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(12.dp),
                            color = if (connectionStatus == true) MaaSGreen else Color.Black,
                            strokeWidth = 1.5.dp
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(text = "Testing...", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    } else {
                        Icon(
                            imageVector = Icons.Default.Power,
                            contentDescription = null,
                            modifier = Modifier.size(13.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = if (connectionStatus == true) "Connected" else "Connect",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFF090D13))
                    .border(1.dp, Color(0xFF17202C), RoundedCornerShape(10.dp))
                    .padding(10.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "DATABASE CREDENTIALS",
                            color = MaaSTextDim,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.sp
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Edit",
                                color = MaaSGreen,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.clickable {
                                    when (selectedTab) {
                                        0 -> {
                                            tempDb = sqlitePath
                                        }
                                        1 -> {
                                            tempHost = redisHost
                                            tempPort = redisPort
                                            tempPass = redisPass
                                            tempDb = ""
                                        }
                                        else -> {
                                            tempHost = sqlHost
                                            tempPort = sqlPort
                                            tempUser = sqlUser
                                            tempPass = sqlPass
                                            tempDb = sqlDb
                                        }
                                    }
                                    showEditCredsDialog = true
                                }
                            )
                            Text(
                                text = if (showDetails) "Hide" else "Show Details",
                                color = MaaSTextDim,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.clickable { showDetails = !showDetails }
                            )
                        }
                    }

                    if (showDetails) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Host: $currentHost", color = MaaSWhite, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                            Text("Port: $currentPort", color = MaaSTextMuted, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("User: $currentUser", color = MaaSTextMuted, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                            Text("DB: $currentDatabase", color = MaaSTextMuted, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = "Password: " + when {
                                        currentPass.isBlank() -> "None (Empty)"
                                        showPassword -> currentPass
                                        else -> "**********"
                                    },
                                    color = if (currentPass.isBlank()) MaaSTextDim else MaaSWhite,
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace
                                )
                                if (currentPass.isNotBlank()) {
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Icon(
                                        imageVector = if (showPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                        contentDescription = "Toggle Password",
                                        tint = MaaSTextDim,
                                        modifier = Modifier
                                            .size(14.dp)
                                            .clickable { showPassword = !showPassword }
                                    )
                                }
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(Color(0xFF141F1A))
                                    .border(1.dp, Color(0xFF1D3B2B), RoundedCornerShape(4.dp))
                                    .clickable {
                                        copyTextToClipboard(context, "DB Connection URI", connectionUri, "Copied connection URI!")
                                    }
                                    .padding(horizontal = 6.dp, vertical = 3.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ContentCopy,
                                    contentDescription = "Copy URI",
                                    tint = MaaSGreen,
                                    modifier = Modifier.size(11.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "Copy URI",
                                    color = MaaSGreen,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SqlExplorerTab(viewModel: MaaSViewModel) {
    var sqlQuery by remember { mutableStateOf("SELECT * FROM users;") }
    val queryResult by viewModel.lastSqlResult.collectAsState()

    val quickQueries = listOf(
        "SELECT * FROM users;",
        "SELECT * FROM deployments;",
        "INSERT INTO users (name, email) VALUES ('Guest Dev', 'guest@cellix.cloud');",
        "SELECT sqlite_version();"
    )

    Column(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(MaaSSurfaceCard)
                .border(1.dp, MaaSSurfaceBorder, RoundedCornerShape(10.dp))
                .padding(12.dp)
        ) {
            Column {
                OutlinedTextField(
                    value = sqlQuery,
                    onValueChange = { sqlQuery = it },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(6.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = MaaSGreen,
                        unfocusedBorderColor = MaaSSurfaceBorder,
                        focusedTextColor = MaaSWhite,
                        unfocusedTextColor = MaaSWhite,
                        focusedContainerColor = Color(0xFF050505),
                        unfocusedContainerColor = Color(0xFF050505)
                    ),
                    textStyle = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp),
                    minLines = 2,
                    maxLines = 4
                )
                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "main.db • SQLite",
                        color = MaaSTextDim,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Button(
                        onClick = { viewModel.executeSql(sqlQuery) },
                        shape = RoundedCornerShape(6.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaaSGreen,
                            contentColor = Color(0xFF000000)
                        ),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                    ) {
                        Icon(imageVector = Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(text = "RUN", fontWeight = FontWeight.Bold, fontSize = 11.sp, maxLines = 1, softWrap = false)
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            quickQueries.forEach { q ->
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color(0xFF141414))
                        .border(1.dp, MaaSSurfaceBorder, RoundedCornerShape(4.dp))
                        .clickable {
                            sqlQuery = q
                            viewModel.executeSql(q)
                        }
                        .padding(horizontal = 6.dp, vertical = 3.dp)
                ) {
                    Text(text = q, color = MaaSTextMuted, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        val res = queryResult
        if (res == null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xFF050505))
                    .border(1.dp, MaaSSurfaceBorder, RoundedCornerShape(8.dp)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Press RUN to query the database",
                    color = MaaSTextDim,
                    fontSize = 12.sp
                )
            }
        } else if (!res.success) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaaSCrimson.copy(alpha = 0.08f))
                    .border(1.dp, MaaSCrimson.copy(alpha = 0.25f), RoundedCornerShape(8.dp))
                    .padding(12.dp)
            ) {
                Text(
                    text = "Error: ${res.errorMessage}",
                    color = MaaSCrimson,
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
        } else {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${res.affectedRows} row(s) in ${res.executionTimeMs}ms",
                    color = MaaSEmerald,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(6.dp))

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xFF050505))
                        .border(1.dp, MaaSSurfaceBorder, RoundedCornerShape(8.dp))
                        .padding(8.dp)
                        .horizontalScroll(rememberScrollState())
                ) {
                    LazyColumn {
                        item {
                            Row(
                                modifier = Modifier
                                    .background(MaaSSurfaceBorder)
                                    .padding(vertical = 6.dp)
                            ) {
                                res.columns.forEach { col ->
                                    Text(
                                        text = col,
                                        color = MaaSWhite,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = FontFamily.Monospace,
                                        modifier = Modifier.width(120.dp).padding(horizontal = 6.dp)
                                    )
                                }
                            }
                        }

                        items(res.rows) { row ->
                            Row(
                                modifier = Modifier
                                    .padding(vertical = 4.dp)
                                    .border(0.5.dp, Color(0xFF1A1A1A))
                            ) {
                                row.forEach { cell ->
                                    Text(
                                        text = cell,
                                        color = MaaSTextMuted,
                                        fontSize = 11.sp,
                                        fontFamily = FontFamily.Monospace,
                                        modifier = Modifier.width(120.dp).padding(horizontal = 6.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RedisExplorerTab(viewModel: MaaSViewModel) {
    val entries by viewModel.redisEntries.collectAsState()
    var newKey by remember { mutableStateOf("") }
    var newValue by remember { mutableStateOf("") }

    Column(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(MaaSSurfaceCard)
                .border(1.dp, MaaSSurfaceBorder, RoundedCornerShape(10.dp))
                .padding(12.dp)
        ) {
            Column {
                Text(
                    text = "SET KEY-VALUE PAIR",
                    color = MaaSTextDim,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedTextField(
                        value = newKey,
                        onValueChange = { newKey = it },
                        modifier = Modifier.weight(0.4f),
                        placeholder = { Text("key", color = MaaSTextDim, fontSize = 11.sp) },
                        shape = RoundedCornerShape(6.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MaaSWhite,
                            unfocusedBorderColor = MaaSSurfaceBorder,
                            focusedTextColor = MaaSWhite,
                            unfocusedTextColor = MaaSWhite
                        ),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = newValue,
                        onValueChange = { newValue = it },
                        modifier = Modifier.weight(0.6f),
                        placeholder = { Text("value or JSON", color = MaaSTextDim, fontSize = 11.sp) },
                        shape = RoundedCornerShape(6.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MaaSWhite,
                            unfocusedBorderColor = MaaSSurfaceBorder,
                            focusedTextColor = MaaSWhite,
                            unfocusedTextColor = MaaSWhite
                        ),
                        singleLine = true
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Button(
                    onClick = {
                        if (newKey.isNotBlank() && newValue.isNotBlank()) {
                            viewModel.setRedisKey(newKey, newValue)
                            newKey = ""
                            newValue = ""
                        }
                    },
                    modifier = Modifier.align(Alignment.End),
                    shape = RoundedCornerShape(6.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaaSWhite,
                        contentColor = Color(0xFF000000)
                    ),
                    enabled = newKey.isNotBlank()
                ) {
                    Icon(imageVector = Icons.Default.Add, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(text = "SET", fontWeight = FontWeight.Bold, fontSize = 11.sp, maxLines = 1, softWrap = false)
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        Text(
            text = "STORED KEYS (${entries.size})",
            color = MaaSTextDim,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.sp
        )

        Spacer(modifier = Modifier.height(6.dp))

        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            items(entries, key = { it.key }) { entry ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xFF0A0A0A))
                        .border(1.dp, MaaSSurfaceBorder, RoundedCornerShape(8.dp))
                        .padding(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = entry.key,
                                color = MaaSWhite,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = entry.value,
                                color = MaaSTextMuted,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }

                        IconButton(
                            onClick = { viewModel.deleteRedisKey(entry.key) },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = "Delete",
                                tint = MaaSCrimson,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ApiAccessTab(viewModel: MaaSViewModel) {
    val context = LocalContext.current
    val metrics by viewModel.metrics.collectAsState()
    val tunnelInfo by viewModel.tunnelInfo.collectAsState()
    val creds = remember { viewModel.getDatabaseCredentials() }
    var currentPassword by remember { mutableStateOf(creds.passwordToken) }
    var selectedSnippet by remember { mutableIntStateOf(0) }

    val snippetTypes = listOf("cURL", "PHP", "Python")

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(MaaSSurfaceCard)
                .border(1.dp, MaaSSurfaceBorder, RoundedCornerShape(10.dp))
                .padding(12.dp)
        ) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(imageVector = Icons.Default.Key, contentDescription = null, tint = MaaSWhite, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "DATABASE CREDENTIALS",
                        color = MaaSTextDim,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color(0xFF050505))
                        .border(1.dp, Color(0xFF1A1A1A), RoundedCornerShape(6.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    CredentialRow(context, "Username", creds.username)
                    CredentialRow(context, "Auth Token", currentPassword)
                    CredentialRow(context, "Database", creds.databaseName)
                    CredentialRow(context, "Endpoint", creds.endpointPath)

                    val baseUrl = tunnelInfo.publicUrl ?: "http://${metrics.localIpAddress}:${creds.localPort}"
                    CredentialRow(context, "Base URL", baseUrl)
                }

                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Token used for Authorization: Bearer header",
                        color = MaaSTextDim,
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )

                    Button(
                        onClick = {
                            currentPassword = viewModel.regenerateDatabasePassword()
                            Toast.makeText(context, "Token regenerated", Toast.LENGTH_SHORT).show()
                        },
                        shape = RoundedCornerShape(4.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1A1A1A), contentColor = MaaSWhite),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Icon(imageVector = Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(12.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(text = "Regenerate", fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(imageVector = Icons.Default.Code, contentDescription = null, tint = MaaSWhite, modifier = Modifier.size(14.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = "INTEGRATION SNIPPETS",
                color = MaaSTextDim,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            snippetTypes.forEachIndexed { index, label ->
                val isSelected = selectedSnippet == index
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(4.dp))
                        .background(if (isSelected) MaaSWhite else Color(0xFF141414))
                        .border(
                            1.dp,
                            if (isSelected) MaaSWhite else MaaSSurfaceBorder,
                            RoundedCornerShape(4.dp)
                        )
                        .clickable { selectedSnippet = index }
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        color = if (isSelected) Color(0xFF000000) else MaaSTextMuted,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        val snippetCode = viewModel.getDbSnippet(
            when (selectedSnippet) {
                1 -> "php"
                2 -> "python"
                else -> "curl"
            }
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(Color(0xFF050505))
                .border(1.dp, Color(0xFF1A1A1A), RoundedCornerShape(8.dp))
        ) {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF0E0E0E))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = snippetTypes[selectedSnippet],
                        color = MaaSTextDim,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Button(
                        onClick = {
                            copyTextToClipboard(context, "Code Snippet", snippetCode, "Copied to clipboard")
                        },
                        shape = RoundedCornerShape(4.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1A1A1A), contentColor = MaaSWhite),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Icon(imageVector = Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(12.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(text = "Copy", fontSize = 10.sp)
                    }
                }

                Text(
                    text = snippetCode,
                    color = MaaSTextMuted,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    lineHeight = 16.sp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(10.dp)
                        .horizontalScroll(rememberScrollState())
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(MaaSSurfaceCard)
                .border(1.dp, MaaSSurfaceBorder, RoundedCornerShape(8.dp))
                .padding(10.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "API ENDPOINT INFO",
                    color = MaaSTextDim,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "• POST /api/v1/sql with JSON body { \"sql\": \"...\", \"database\": \"main.db\" }",
                    color = MaaSTextMuted,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace
                )
                Text(
                    text = "• Authorization: Bearer <your-token>",
                    color = MaaSTextMuted,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace
                )
                Text(
                    text = "• Returns JSON with columns, rows, affectedRows, executionTimeMs",
                    color = MaaSTextMuted,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace
                )
                Text(
                    text = "• Works from local Wi-Fi or over Cloudflare Tunnel",
                    color = MaaSTextMuted,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
    }
}

private fun copyTextToClipboard(context: Context, label: String, text: String, toastMessage: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
    Toast.makeText(context, toastMessage, Toast.LENGTH_SHORT).show()
}

@Composable
private fun CredentialRow(context: Context, label: String, value: String) {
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
            modifier = Modifier.width(80.dp)
        )
        Text(
            text = value,
            color = MaaSWhite,
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        IconButton(
            onClick = {
                copyTextToClipboard(context, label, value, "$label copied")
            },
            modifier = Modifier.size(24.dp)
        ) {
            Icon(imageVector = Icons.Default.ContentCopy, contentDescription = "Copy", tint = MaaSTextDim, modifier = Modifier.size(12.dp))
        }
    }
}

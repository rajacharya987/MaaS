package com.wiperspace.maas.viewmodel

import android.app.Application
import androidx.compose.runtime.State
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.wiperspace.maas.engine.CloudflareTunnelManager
import com.wiperspace.maas.engine.CloudflareConfig
import com.wiperspace.maas.engine.TunnelInfo
import com.wiperspace.maas.engine.TunnelStatus
import com.wiperspace.maas.engine.DatabaseCredentials
import com.wiperspace.maas.engine.EmbeddedWebServer
import com.wiperspace.maas.engine.LocalDatabaseManager
import com.wiperspace.maas.engine.MaaSServiceManager
import com.wiperspace.maas.engine.MaaSStorageManager
import com.wiperspace.maas.engine.QueryResult
import com.wiperspace.maas.engine.RedisEntry
import com.wiperspace.maas.engine.StorageItem
import com.wiperspace.maas.engine.SystemMetricsCollector
import com.wiperspace.maas.model.LogEntry
import com.wiperspace.maas.model.LogLevel
import com.wiperspace.maas.model.ServiceItem
import com.wiperspace.maas.model.ServiceStatus
import com.wiperspace.maas.model.SystemMetrics
import com.wiperspace.maas.service.MaaSDaemonService
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import com.wiperspace.maas.engine.UbuntuState
import com.wiperspace.maas.model.ContainerProcess
import com.wiperspace.maas.model.UbuntuTerminalTab
import com.wiperspace.maas.ui.terminal.TerminalTheme
import kotlinx.coroutines.withContext

class MaaSViewModel(application : Application) : AndroidViewModel(application) {
    val storageManager = MaaSStorageManager(application)
    val tunnelManager = CloudflareTunnelManager(application)
    val metricsCollector = SystemMetricsCollector(application)
    val dbManager = LocalDatabaseManager(application, storageManager)

    val cfConfig: StateFlow<CloudflareConfig> = tunnelManager.config
    val tunnelInfo: StateFlow<TunnelInfo> = tunnelManager.tunnelState
    val managedDnsRecords: StateFlow<List<com.wiperspace.maas.engine.CloudflareDnsRecord>> = tunnelManager.managedDnsRecords

    private val _logs = MutableStateFlow<List<LogEntry>>(emptyList())
    val logs: StateFlow<List<LogEntry>> = _logs.asStateFlow()

    val directTermuxSDK = com.wiperspace.maas.engine.DirectTermuxSDK(
        context = application,
        logCallback = {addLog(it)}
    )

    val sdkState: StateFlow<com.wiperspace.maas.engine.TermuxSDKState> = directTermuxSDK.sdkState

    val ubuntuManager = com.wiperspace.maas.engine.UbuntuContainerManager(
        context = application,
        directTermuxSDK = directTermuxSDK,
        logCallback = {addLog(it)}
    )

    val UbuntuState: StateFlow<com.wiperspace.maas.engine.UbuntuState> = ubuntuManager.ubuntuState
    val termuxBidrge: com.wiperspace.maas.engine.TermuxBridge = com.wiperspace.maas.engine.TermuxBridge(
        context = application,
        logCallback = {addLog(it)}
    )

    val ec2Status: StateFlow<com.wiperspace.maas.engine.EC2EnvironmentStatus> = termuxBidrge.Status
    val termuxResult: StateFlow<com.wiperspace.maas.engine.TermuxCommandResult> = termuxBidrge.lastResult
    val isTermuxBusy: StateFlow<Boolean> = termuxBidrge.isBusy


}
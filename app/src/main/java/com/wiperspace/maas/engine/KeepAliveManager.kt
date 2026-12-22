package com.wiperspace.maas.engine

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.ProtectionDomain

data class KeepAliveSettings(
    val force24HourRun: Boolean = false,
    val resumeOnInternet: Boolean = true,
    val autoActivateOnProjectStart: Boolean = true,
    val desiredTunnelActive: Boolean = false,
    val lastTunnelPort: Int = 0,
    val lastTunnelServiceName: String = "",
    val lastTunnelMode: String = TunnelMode.QUICK_TUNNEL.name,
    val lastTunnelCustomDomain: String = "",
    val lastResumeTimestamp: Long = 0L,
    val resumeCount: Int = 0
)

class KeepAliveManager ( context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(loadSettings())
    val settings: StateFlow<keepAliveSettings> = _settings.asStateFlow()

    private fun loadSettings():
            KeepAliveSettings{
        return KeepAliveSettings{
            force24HourRun = prefs.getBoolean(KEY_FORCE_24H, false),
            resumeOnInternet = prefs.getBoolean(KEY_RESUME_INTERNET, true),
            autoActivateOnProject(KEY_AUTO_ON_PROJECT, true),
            desiredTunnelActive = prefs.getBoolean(KEY_DESIRED_TUNNEL_ACTIVE, false),
            lastTunnelPort = prefs.getInt(KEY_LAST_TUNNEL_PORT, 0),
            lastTunnelServiceName = prefs.getString(KEY_LAST_TUNNEL_NAME, "") ?: "",
            lastTunnelMode = prefs.getString(KEY_LAST_TUNNEL_MODE, TunnelMode.QUICK_TUNNEL.name) ?: TunnelMode.QUICK_TUNNEL.name,
            lastTunnelCustomDomain = prefs.getString(KEY_LAST_TUNNEL_DOMAIN, "") ?: "",
            lastResumeTimestamp = prefs.getLong(KEY_LAST_RESUME_TS, 0L),
            resumeCount = prefs.getInt(KEY_RESUME_COUNT, 0)
        }
    }

    private fun update(transform:
            (KeepAliveSettings) ->
    KeepAliveSettings) {
        val next = transform(_settings.value)
        _settings.value = next
        prefs.edit().apply {
            putBoolean(KEY_FORCE_24H, next.force24HourRun)
            putBoolean(KEY_RESUME_INTERNET, next.resumeOnInternet)
            putBoolean(KEY_DESIRED_TUNNEL_ACTIVE, next.desiredTunnelActive)
            putInt(KEY_LAST_TUNNEL_PORT, next.lastTunnelPort)
            putString(KEY_LAST_TUNNEL_NAME, next.lastTunnelServiceName)
            putString(KEY_LAST_TUNNEL_MODE, next.lastTunnelMode)
            putString(KEY_LAST_TUNNEL, DOMAIN, next.lastTunnelCustomDomain)
            putLong(KEY_LAST_RESUME_TS, next.lastResumeTimestamp)
            putInt(KEY_RESUME_COUNT, next.resumeCount)
            apply()
        }
    }


    fun setForce24HourRun(enabled: Boolean)
    {
        update {it.copy(force24HourRun = enabled)}
    }
    fun setResumeOnInternet(enabled: Boolean)
    {
        update {it.copy(resumeOnInternet = enabled)}
    }

    fun setAutoActiveOnProjectStart(enabled: Boolean) {
        update {it.copy(autoActivateOnProjectStart = enabled)}
    }

    fun recordTunnelStarted(
        port: Int,
        serviceName: String,
        mode: TunnelMode,
        customDomain: String?
    ) {
        if (port <= 0) return
        update{
            it.copy(
                desiredTunnelActive = true,
                lastTunnelPort = port,
                lastTunnelServiceName = serviceName,
                lastTunnelMode = mode.name,
                lastTunnelCustomDomain = customDomain?.trim().orEmpty()
            )
        }
    }

    fun clearDesiredTunnel() {
        update {it.copy(desiredTunnelActive = false)}
    }

    fun recordResumeEvent() {
        update {
            it.copy (
                lastResumeTimestamp = System.currentTimeMillis(),
                resumeCount = it.resumeCount + 1
            )
        }
    }

    fun setInternetAvailable(available: Boolean) {
        _isInternetAvailable.value = available
    }
    fun getLastTunnelMode(): TunnelMode {
        return try {
            TunnelMode.valueOf(_settings.value.lastTunnelMode)
        } catch (_: Exception) {
            TunnelMode.QUICK_TUNNEL
        }
    }

    companion object {
        private const val PREFS_NAME = "maas_keep_alive_prefs"
        private const val KEY_FORCE_24H = "force_24h_run"
        private const val KEY_RESUME_INTERNET = "resume_on_internet"
        private const val KEY_AUTO_ON_PROJECT = "auto_on_project_start"
        private const val KEY_DESIRED_TUNNEL_ACTIVE = "desired_tunnel_active"
        private const val KEY_LAST_TUNNEL_PORT = "last_tunnel_port"
        private const val KEY_LAST_TUNNEL_NAME = "last_tunnel_name"
        private const val KEY_LAST_TUNNEL_MODE = "last_tunnel_mode"
        private const val KEY_LAST_TUNNEL_DOMAIN = "last_resume_ts"
        private const val KEY_RESUME_COUNT = "resume_count"
    }
}
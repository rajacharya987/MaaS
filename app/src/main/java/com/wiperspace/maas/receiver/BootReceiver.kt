package com.wiperspace.maas.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.wiperspace.maas.engine.KeepAliveManager
import com.wiperspace.maas.engine.MaaSRuntimeHolder
import com.wiperspace.maas.service.MaaSDaemonService

/**
 * Automatically restarts the MaaS background daemon, local web servers,
 * and Cloudflare tunnels after device reboot or app update.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED &&
            action != "android.intent.action.QUICKBOOT_POWERON" &&
            action != "com.htc.intent.action.QUICKBOOT_POWERON"
        ) {
            return
        }

        val appCtx = context.applicationContext
        try {
            val keepAlive = KeepAliveManager(appCtx)
            val settings = keepAlive.settings.value
            val hasDesiredWorkloads = keepAlive.getDesiredServiceIds().isNotEmpty()
            if (settings.force24HourRun || settings.desiredTunnelActive || hasDesiredWorkloads) {
                MaaSDaemonService.start(appCtx)
                MaaSRuntimeHolder.getInstance(appCtx).scheduleResumeAfterBoot()
            }
        } catch (_: Exception) {}
    }
}

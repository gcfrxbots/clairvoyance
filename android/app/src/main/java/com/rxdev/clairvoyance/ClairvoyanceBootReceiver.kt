package com.rxdev.clairvoyance

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Restarts the always-ready watch bridge after device reboot or app update
 * when Background Watch Sync is enabled.
 */
class ClairvoyanceBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED || action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            val enabled = (context.applicationContext as? ClairvoyanceApp)
                ?.store?.load()?.backgroundWatchSyncEnabled == true
            if (enabled) {
                ClairvoyanceWatchSessionService.startAlwaysOn(context.applicationContext)
            }
        }
    }
}

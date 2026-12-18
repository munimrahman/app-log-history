package com.munim.browselog

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Starts the dashboard server again after the phone restarts, so it does not need the app to be
 * opened by hand every time. Starting a foreground service from a BOOT_COMPLETED receiver is one
 * of the cases Android still allows even while the app is in the background.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent?) {
        if (intent?.action == Intent.ACTION_BOOT_COMPLETED) {
            try {
                DashboardService.start(ctx)
            } catch (e: Exception) {
            }
        }
    }
}

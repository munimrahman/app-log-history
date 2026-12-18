package com.munim.browselog

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import java.net.NetworkInterface

/**
 * Foreground service that keeps DashboardServer alive so the LAN dashboard stays reachable
 * even while the app itself is in the background. Shows a persistent notification with the
 * URL to open on another device on the same WiFi.
 */
class DashboardService : Service() {

    private var server: DashboardServer? = null

    override fun onCreate() {
        super.onCreate()
        server = DashboardServer(this).also { it.start() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(NOTIF_ID, buildNotification())
        return START_STICKY
    }

    override fun onDestroy() {
        server?.stop()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun buildNotification(): Notification {
        val mgr = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (mgr.getNotificationChannel(CHANNEL_ID) == null) {
            mgr.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Dashboard", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val openApp = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val ip = localIp() ?: "this phone's IP"
        return Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("Dashboard running")
            .setContentText("http://$ip:8090  (same WiFi)")
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentIntent(openApp)
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "dashboard"
        private const val NOTIF_ID = 42

        /** The phone's own address on the local WiFi network, e.g. "192.168.0.105". */
        fun localIp(): String? {
            try {
                val ifaces = NetworkInterface.getNetworkInterfaces() ?: return null
                for (iface in ifaces) {
                    if (!iface.isUp || iface.isLoopback) continue
                    for (addr in iface.inetAddresses) {
                        if (addr.isLoopbackAddress) continue
                        val host = addr.hostAddress ?: continue
                        // IPv4 only, and skip link-local/IPv6 addresses for a cleaner URL.
                        if (host.contains(':')) continue
                        return host
                    }
                }
            } catch (e: Exception) {
            }
            return null
        }

        fun start(ctx: Context) {
            ctx.startForegroundService(Intent(ctx, DashboardService::class.java))
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, DashboardService::class.java))
        }
    }
}

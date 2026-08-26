package com.aalter.liveagent.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.aalter.liveagent.AppContainer
import com.aalter.liveagent.MainActivity
import com.aalter.liveagent.R
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * خدمة أمامية تبقي الاتصال بالوكيل حيّاً أثناء البث — أندرويد لا يقتل التطبيق
 * والإشعار يعرض حالة الوكيل لحظة بلحظة.
 */
class LiveService : Service() {

    private var watchJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        startForeground(NOTIFICATION_ID, buildNotification(getString(R.string.notification_running), manager))

        val repo = AppContainer.repository(applicationContext)
        repo.connect()

        watchJob?.cancel()
        watchJob = AppContainer.scope.launch {
            repo.ui.collectLatest { state ->
                val agent = state.agent
                val text = when {
                    !state.serverOnline -> getString(R.string.status_disconnected)
                    agent.running && agent.connected && agent.username.isNotEmpty() ->
                        getString(R.string.notification_running) + " · @" + agent.username
                    agent.running -> getString(R.string.notification_running)
                    else -> getString(R.string.notification_stopped)
                }
                manager.notify(NOTIFICATION_ID, buildNotification(text, manager))
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        watchJob?.cancel()
        watchJob = null
        super.onDestroy()
    }

    private fun buildNotification(text: String, manager: NotificationManager): Notification {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel),
                NotificationManager.IMPORTANCE_LOW
            )
            manager.createNotificationChannel(channel)
        }
        val contentIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(text)
            .setContentIntent(contentIntent)
            .setOngoing(true)
            .setSilent(true)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "agent-status"
        private const val NOTIFICATION_ID = 4711

        fun start(context: Context) {
            val intent = Intent(context, LiveService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, LiveService::class.java))
        }
    }
}

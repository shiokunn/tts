package dev.irodori.tts.core

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import dev.irodori.tts.IrodoriApp
import dev.irodori.tts.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Foreground service that keeps [GenerationController] (and this process) alive while
 * the app is in the background, mirroring progress/cancel into the system notification.
 *
 * Type: `mediaProcessing` on Android 15+ (purpose-built for time-consuming media work),
 * `dataSync` on older versions. The 6-hours-per-24h cap therefore only matters as a
 * safety net; [onTimeout] always cancels and stops promptly.
 */
class GenerationService : Service() {

    companion object {
        private const val TAG = "GenerationService"

        const val ACTION_CANCEL = "dev.irodori.tts.intent.action.CANCEL_GENERATION"

        private const val CHANNEL_ID = "generation"
        private const val NOTIFICATION_ID = 1001
        private const val COMPLETION_NOTIFICATION_ID = 1002
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var collectorStarted = false
    private var finishedJobId = 0L

    private val controller: GenerationController
        get() = (application as IrodoriApp).container.generation

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Promote to foreground synchronously: startForegroundService() allows only a
        // few seconds before the system declares ForegroundServiceDidNotStartInTime.
        // Call the framework method directly: AndroidX ServiceCompat masks out type
        // bits it does not know (on API 34 builds that strips the API 35
        // mediaProcessing bit to none, which targetSdk 34+ then rejects with
        // InvalidForegroundServiceTypeException and crashes the process).
        promoteToForeground(buildOngoingNotification(controller.state.value))

        if (intent?.action == ACTION_CANCEL) {
            controller.cancel()
            return START_NOT_STICKY
        }

        if (!collectorStarted) {
            collectorStarted = true
            scope.launch {
                controller.state.collect { state ->
                    when {
                        state.jobId == 0L -> Unit
                        state.isRunning -> {
                            notificationManager.notify(
                                NOTIFICATION_ID,
                                buildOngoingNotification(state),
                            )
                        }
                        state.isTerminal -> finishWith(state)
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        controller.cancel()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf(startId)
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun finishWith(state: GenerationJobState) {
        if (state.jobId == finishedJobId) return
        finishedJobId = state.jobId
        stopForeground(STOP_FOREGROUND_REMOVE)
        if (!isAppInForeground()) {
            when {
                state.result != null -> notificationManager.notify(
                    COMPLETION_NOTIFICATION_ID,
                    buildCompletionNotification(state.result),
                )
                state.errorMessage != null -> notificationManager.notify(
                    COMPLETION_NOTIFICATION_ID,
                    buildFailureNotification(state.errorMessage),
                )
                else -> Unit // user-cancelled: stay quiet
            }
        }
        stopSelf()
    }

    private fun isAppInForeground(): Boolean =
        (application as IrodoriApp).isInForeground

    private fun promoteToForeground(notification: android.app.Notification) {
        val types = listOf(
            foregroundType(),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
        ).distinct()
        for (type in types) {
            try {
                startForeground(NOTIFICATION_ID, notification, type)
                return
            } catch (t: Throwable) {
                // Never let promotion crash the app: generation continues in the
                // controller without background protection if both types fail.
                Log.e(TAG, "startForeground failed (type=$type); retrying/stopping", t)
            }
        }
        stopSelf()
    }

    private fun foregroundType(): Int =
        if (Build.VERSION.SDK_INT >= 35) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING
        } else {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        }

    private val notificationManager: NotificationManager
        get() = getSystemService(NotificationManager::class.java)

    private fun ensureChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "音声生成",
            NotificationManager.IMPORTANCE_LOW,
        )
        notificationManager.createNotificationChannel(channel)
    }

    private fun buildOngoingNotification(state: GenerationJobState): android.app.Notification {
        val percent = (state.progress.coerceIn(0f, 1f) * 100).toInt()
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle("音声を生成しています")
            .setContentText(state.stage.ifBlank { "準備中…" })
            .setProgress(100, percent, percent <= 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(openAppIntent())
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                "キャンセル",
                cancelIntent(),
            )
            .build()
    }

    private fun buildCompletionNotification(result: GenerationOutcome): android.app.Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("生成が完了しました")
            .setContentText(result.text.replace('\n', ' ').take(80))
            .setStyle(NotificationCompat.BigTextStyle().bigText(result.text))
            .setAutoCancel(true)
            .setContentIntent(openAppIntent())
            .build()

    private fun buildFailureNotification(message: String): android.app.Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_warning)
            .setContentTitle("生成に失敗しました")
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setAutoCancel(true)
            .setContentIntent(openAppIntent())
            .build()

    private fun openAppIntent(): PendingIntent {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            this,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun cancelIntent(): PendingIntent {
        val intent = Intent(this, GenerationService::class.java).setAction(ACTION_CANCEL)
        return PendingIntent.getService(
            this,
            1,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}

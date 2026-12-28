package io.github.first_uninteresting_username.galleon.edit

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.os.Build
import android.os.IBinder
import io.github.first_uninteresting_username.galleon.GalleonApplication
import io.github.first_uninteresting_username.galleon.R
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Keeps the app running while [VideoSaver] works, and shows its progress. */
class VideoSaveService : Service() {
    private val saver get() = (application as GalleonApplication).videoSaver
    private val notifications by lazy { getSystemService(NotificationManager::class.java) }
    private val scope: CoroutineScope = MainScope()
    private var watching: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL) {
            saver.cancel()
            return START_NOT_STICKY
        }
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.saving_videos), NotificationManager.IMPORTANCE_LOW),
        )
        startForeground(
            RUNNING_ID,
            progressNotification(0),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            },
        )
        watching?.cancel()
        watching = scope.launch {
            // Android ignores notifications that change too often.
            saver.state
                .map { save -> (save?.status as? VideoSave.Running)?.let { (it.progress * 100).roundToInt() } ?: save }
                .distinctUntilChanged()
                .collect { if (it is Int) notifications.notify(RUNNING_ID, progressNotification(it)) else finish() }
        }
        return START_NOT_STICKY
    }

    /** Android stops such work after several hours. */
    override fun onTimeout(startId: Int, fgsType: Int) = saver.cancel()

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun finish() {
        val status = saver.state.value?.status
        if (!saver.isWatched) {
            when (status) {
                is VideoSave.Done -> notifications.notify(RESULT_ID, doneNotification(status))
                is VideoSave.Failed -> notifications.notify(
                    RESULT_ID,
                    notification(if (status.needsSpace) R.string.not_enough_space else R.string.cannot_save_video)
                        .build(),
                )
                else -> {}
            }
            // Not cleared, so that an editor that is still open can react when the user returns.
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun notification(title: Int) = Notification.Builder(this, CHANNEL)
        .setSmallIcon(R.drawable.ic_photos)
        .setContentTitle(getString(title))
        .setAutoCancel(true)

    private fun progressNotification(percent: Int): Notification {
        val cancel = PendingIntent.getService(
            this,
            0,
            Intent(this, VideoSaveService::class.java).setAction(ACTION_CANCEL),
            PendingIntent.FLAG_IMMUTABLE,
        )
        return notification(R.string.saving_video)
            .setProgress(100, percent, percent == 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(this, R.drawable.ic_close),
                    getString(R.string.cancel),
                    cancel,
                ).build(),
            )
            .build()
    }

    private fun doneNotification(done: VideoSave.Done): Notification {
        val view = Intent(Intent.ACTION_VIEW).setDataAndType(done.uri, done.mimeType)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return notification(R.string.copy_saved)
            .setContentIntent(PendingIntent.getActivity(this, 0, view, IMMUTABLE_LATEST))
            .build()
    }

    private companion object {
        const val ACTION_CANCEL = "cancel"
        const val CHANNEL = "saving"
        const val RUNNING_ID = 1
        const val RESULT_ID = 2
        const val IMMUTABLE_LATEST = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    }
}

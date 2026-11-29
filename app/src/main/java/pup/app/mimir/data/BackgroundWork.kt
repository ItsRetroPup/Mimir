package pup.app.mimir.data

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import pup.app.mimir.MainActivity
import pup.app.mimir.R

/**
 * Tells Android that Mimir is busy, so it isn't killed during a long batch.
 *
 * Without this, Android treats Mimir as a background app as soon as the screen turns off or the
 * player switches apps. Background apps that keep the CPU busy (a converter running for hours does)
 * get frozen or killed, which ends the batch with no error. A foreground service, with its
 * notification, is Android's way of saying "the user is waiting on this work, leave it running".
 *
 * The work itself still runs in the ViewModel; [BackgroundWorkService] only holds the app in the
 * foreground while [begin] and [end] bracket a batch.
 */
object BackgroundWork {
    private const val TAG = "Mimir.Work"

    /** True while a batch is running. The service watches it to know when to stop. */
    val active = MutableStateFlow(false)

    fun begin(context: Context) {
        active.value = true
        // A failure here (for example Android refusing the service) must never stop the batch,
        // it only means the batch isn't protected while the screen is off.
        runCatching {
            context.startForegroundService(Intent(context, BackgroundWorkService::class.java))
        }.onFailure { Log.w(TAG, "Unable to start the background work service", it) }
    }

    fun end() {
        // The service stops itself. Calling stopService() before the service has shown its
        // notification makes Android crash the app, which a quick batch could easily do.
        active.value = false
    }
}

class BackgroundWorkService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var watcher: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Android requires startForeground() within a few seconds of startForegroundService().
        val started = runCatching {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification(),
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0,
            )
        }
        if (started.isFailure) {
            Log.w("Mimir.Work", "Unable to show the background work notification", started.exceptionOrNull())
            stopSelf(startId)
            return START_NOT_STICKY
        }
        watcher?.cancel()
        watcher = scope.launch {
            // Waits for the batch to end, even if it ended before the service got here.
            BackgroundWork.active.first { !it }
            // stopSelf(startId) does nothing if a newer batch has started the service again since.
            stopSelf(startId)
        }
        // If Android kills the app anyway, don't restart the service: there is no batch to protect.
        return START_NOT_STICKY
    }

    /**
     * Android 15 limits data-sync services to 6 hours a day and calls this when time runs out.
     * The service has to stop within seconds or Android crashes the app. The batch carries on,
     * just without the protection, and its stats are already saved game by game.
     */
    override fun onTimeout(startId: Int, fgsType: Int) {
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun notification(): android.app.Notification {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, getString(R.string.work_channel_name), NotificationManager.IMPORTANCE_LOW),
        )
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_work_notification)
            .setContentTitle(getString(R.string.work_notification_title))
            .setContentText(getString(R.string.work_notification_text))
            .setContentIntent(openApp)
            .setOngoing(true)
            .setSilent(true)
            .build()
    }

    private companion object {
        const val CHANNEL_ID = "background_work"
        const val NOTIFICATION_ID = 1
    }
}

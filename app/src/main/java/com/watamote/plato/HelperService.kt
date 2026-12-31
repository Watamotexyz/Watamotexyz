package com.watamote.plato

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.Process
import android.util.DisplayMetrics
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import com.watamote.plato.ui.MainActivity
import java.util.concurrent.Executors

/** Keeps the screen capture, the overlay and the [Watcher] alive while the user is in Plato. */
class HelperService : Service() {

    private val main = Handler(Looper.getMainLooper())
    private val thread = HandlerThread("plato-helper")
    private lateinit var worker: Handler
    /** Thinks ahead, and leaves the processor to the game whenever it needs it. */
    private val background = Executors.newSingleThreadExecutor { task ->
        Thread({
            Process.setThreadPriority(5 * Process.THREAD_PRIORITY_LESS_FAVORABLE)
            task.run()
        }, "plato-ahead")
    }
    private var projection: MediaProjection? = null
    private var capture: ScreenCapture? = null
    private var overlay: Overlay? = null

    override fun onCreate() {
        super.onCreate()
        thread.start()
        worker = Handler(thread.looper)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startAsForeground()
        val code = intent?.getIntExtra(EXTRA_CODE, 0) ?: 0
        @Suppress("DEPRECATION")
        val data: Intent? = intent?.getParcelableExtra(EXTRA_DATA)
        if (capture != null) return START_NOT_STICKY
        if (code == 0 || data == null) {
            stopSelf()
            return START_NOT_STICKY
        }

        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        getSystemService(WindowManager::class.java).defaultDisplay.getRealMetrics(metrics)
        val width = metrics.widthPixels
        val height = metrics.heightPixels

        val granted = getSystemService(MediaProjectionManager::class.java).getMediaProjection(code, data)
        granted.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() = stopSelf()
        }, main)
        projection = granted
        val screen = ScreenCapture(granted, width, height, metrics.densityDpi, worker)
        capture = screen
        val options = Options(this)
        val watcher = Watcher(
            this, options, worker, screen, width,
            onMain = { block -> main.post { overlay?.block() } },
            inBackground = { task -> if (!background.isShutdown) background.execute(task) }
        )
        overlay = Overlay(
            this, width, height,
            onTap = { worker.post { watcher.onBubbleTap() } },
            onLongPress = { worker.post { watcher.onBubbleLongPress() } },
            onScreenTap = { x, y -> worker.post { watcher.onScreenTap(x, y) } },
            onMenu = { isOpen -> worker.post { watcher.onMenu(isOpen) } },
            onButtonMoved = { area -> worker.post { watcher.onButtonMoved(area) } }
        ).apply { setPlaysAlone(options.playsAlone) }
        watcher.start()
        if (options.playsAlone) Hand.prepare(this)
        running = this
        return START_NOT_STICKY
    }

    private fun startAsForeground() {
        val channelId = "capture"
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(channelId, getString(R.string.channel_capture), NotificationManager.IMPORTANCE_LOW)
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notification: Notification = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle(getString(R.string.notif_capture_title))
            .setContentText(getString(R.string.notif_capture_text))
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(1, notification)
        }
    }

    override fun onDestroy() {
        background.shutdownNow()
        worker.removeCallbacksAndMessages(null)
        val closing = capture
        val stopping = projection
        worker.post {
            closing?.close()
            stopping?.stop()
        }
        thread.quitSafely()
        capture = null
        projection = null
        main.removeCallbacksAndMessages(null)
        overlay?.remove()
        overlay = null
        running = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val EXTRA_CODE = "result_code"
        private const val EXTRA_DATA = "data"

        /** Main thread only. */
        @SuppressLint("StaticFieldLeak") // cleared when the service stops
        private var running: HelperService? = null
        val isRunning get() = running != null

        /** After a change made in the main screen. */
        fun refreshOptions() {
            running?.let { it.overlay?.setPlaysAlone(Options(it).playsAlone) }
        }

        fun start(context: Context, resultCode: Int, data: Intent) {
            context.startForegroundService(
                Intent(context, HelperService::class.java)
                    .putExtra(EXTRA_CODE, resultCode)
                    .putExtra(EXTRA_DATA, data)
            )
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, HelperService::class.java))
        }
    }
}

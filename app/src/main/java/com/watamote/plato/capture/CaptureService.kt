package com.watamote.plato.capture

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.PointF
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.util.DisplayMetrics
import android.view.WindowManager
import com.watamote.plato.R
import com.watamote.plato.analysis.GameState
import com.watamote.plato.analysis.GameStateBus
import com.watamote.plato.analysis.MiniGolfAnalyzer
import com.watamote.plato.analysis.TrajectoryPlanner
import com.watamote.plato.ui.MainActivity

class CaptureService : Service() {

    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var thread: HandlerThread? = null
    private var handler: Handler? = null

    private val analyzer = MiniGolfAnalyzer()
    private val planner = TrajectoryPlanner()

    @Volatile private var isAnalyzing = false
    @Volatile private var lastAnalysisMs = 0L

    override fun onCreate() {
        super.onCreate()
        startAsForeground()
        thread = HandlerThread("capture-analysis").also { it.start() }
        handler = Handler(thread!!.looper)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, 0) ?: 0
        val data: Intent? = if (Build.VERSION.SDK_INT >= 33) {
            intent?.getParcelableExtra(EXTRA_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent?.getParcelableExtra(EXTRA_DATA)
        }
        if (resultCode != 0 && data != null) {
            setupProjection(resultCode, data)
        }
        return START_NOT_STICKY
    }

    private fun startAsForeground() {
        val channelId = "capture"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val mgr = getSystemService(NotificationManager::class.java)
            if (mgr.getNotificationChannel(channelId) == null) {
                mgr.createNotificationChannel(
                    NotificationChannel(
                        channelId,
                        getString(R.string.channel_capture),
                        NotificationManager.IMPORTANCE_LOW
                    )
                )
            }
        }
        val pendingFlags = if (Build.VERSION.SDK_INT >= 23)
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        else PendingIntent.FLAG_UPDATE_CURRENT

        val pi = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), pendingFlags
        )
        val notif: Notification = androidx.core.app.NotificationCompat.Builder(this, channelId)
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle(getString(R.string.notif_capture_title))
            .setContentText(getString(R.string.notif_capture_text))
            .setContentIntent(pi)
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(1, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(1, notif)
        }
    }

    private fun setupProjection(resultCode: Int, data: Intent) {
        val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projection = mpm.getMediaProjection(resultCode, data).also {
            it.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() { stopSelf() }
            }, handler)
        }

        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getRealMetrics(metrics)
        val w = metrics.widthPixels
        val h = metrics.heightPixels
        val density = metrics.densityDpi

        reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2).apply {
            setOnImageAvailableListener({ r -> onFrame(r, w, h) }, handler)
        }
        virtualDisplay = projection!!.createVirtualDisplay(
            "plato-capture",
            w, h, density,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader!!.surface, null, handler
        )
    }

    private fun onFrame(r: ImageReader, w: Int, h: Int) {
        if (isAnalyzing) {
            runCatching { r.acquireLatestImage()?.close() }
            return
        }
        val now = System.currentTimeMillis()
        if (now - lastAnalysisMs < 150) {
            runCatching { r.acquireLatestImage()?.close() }
            return
        }
        lastAnalysisMs = now

        val image = runCatching { r.acquireLatestImage() }.getOrNull() ?: return
        val plane = image.planes[0]
        val buffer = plane.buffer
        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride
        val rowPadding = rowStride - pixelStride * w
        val bmp = Bitmap.createBitmap(
            w + rowPadding / pixelStride, h, Bitmap.Config.ARGB_8888
        )
        bmp.copyPixelsFromBuffer(buffer)
        image.close()

        val cropped = if (bmp.width != w) {
            Bitmap.createBitmap(bmp, 0, 0, w, h).also { bmp.recycle() }
        } else bmp

        isAnalyzing = true
        handler?.post {
            try {
                val det = analyzer.analyze(cropped)
                val ball = det.ball
                val hole = det.hole
                val traj = if (ball != null && hole != null) {
                    planner.plan(ball, hole, det.playfieldMask, det.maskW, det.maskH, det.scale)
                } else emptyList()
                val label = when {
                    ball == null -> "Pas de balle détectée"
                    hole == null -> "Pas de trou détecté"
                    traj.size <= 2 -> "Tir direct"
                    else -> "${traj.size - 2} rebond(s)"
                }
                GameStateBus.publish(
                    GameState(
                        detected = ball != null || hole != null,
                        ball = ball,
                        hole = hole,
                        trajectory = traj,
                        screenWidth = w,
                        screenHeight = h,
                        label = label
                    )
                )
            } finally {
                cropped.recycle()
                isAnalyzing = false
            }
        }
    }

    override fun onDestroy() {
        runCatching { virtualDisplay?.release() }
        runCatching { reader?.close() }
        runCatching { projection?.stop() }
        virtualDisplay = null; reader = null; projection = null
        thread?.quitSafely(); thread = null
        GameStateBus.publish(GameState.EMPTY)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val EXTRA_RESULT_CODE = "result_code"
        private const val EXTRA_DATA = "data"

        fun start(ctx: Context, resultCode: Int, data: Intent) {
            val i = Intent(ctx, CaptureService::class.java).apply {
                putExtra(EXTRA_RESULT_CODE, resultCode)
                putExtra(EXTRA_DATA, data)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                ctx.startForegroundService(i)
            } else {
                ctx.startService(i)
            }
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, CaptureService::class.java))
        }
    }
}

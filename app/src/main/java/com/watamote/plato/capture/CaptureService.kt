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
import com.watamote.plato.analysis.CalibrationStore
import com.watamote.plato.analysis.FrameStore
import com.watamote.plato.analysis.GameState
import com.watamote.plato.analysis.GameStateBus
import com.watamote.plato.ui.MainActivity
import kotlin.math.max

class CaptureService : Service() {

    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var thread: HandlerThread? = null
    private var handler: Handler? = null

    @Volatile private var lastFrameMs = 0L
    private val targetWidth = 360

    override fun onCreate() {
        super.onCreate()
        startAsForeground()
        thread = HandlerThread("capture").also { it.start() }
        handler = Handler(thread!!.looper)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, 0) ?: 0
        val data: Intent? = if (Build.VERSION.SDK_INT >= 33) {
            intent?.getParcelableExtra(EXTRA_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION") intent?.getParcelableExtra(EXTRA_DATA)
        }
        if (resultCode != 0 && data != null) setupProjection(resultCode, data)
        return START_NOT_STICKY
    }

    private fun startAsForeground() {
        val channelId = "capture"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val mgr = getSystemService(NotificationManager::class.java)
            if (mgr.getNotificationChannel(channelId) == null) {
                mgr.createNotificationChannel(
                    NotificationChannel(
                        channelId, getString(R.string.channel_capture),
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
            .setContentIntent(pi).setOngoing(true).build()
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
        @Suppress("DEPRECATION") wm.defaultDisplay.getRealMetrics(metrics)
        val w = metrics.widthPixels; val h = metrics.heightPixels
        reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2).apply {
            setOnImageAvailableListener({ r -> onFrame(r, w, h) }, handler)
        }
        virtualDisplay = projection!!.createVirtualDisplay(
            "plato-capture", w, h, metrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader!!.surface, null, handler
        )
    }

    private fun onFrame(r: ImageReader, w: Int, h: Int) {
        val now = System.currentTimeMillis()
        if (now - lastFrameMs < 120) {
            runCatching { r.acquireLatestImage()?.close() }
            return
        }
        lastFrameMs = now

        val image = runCatching { r.acquireLatestImage() }.getOrNull() ?: return
        val plane = image.planes[0]
        val buffer = plane.buffer
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        val rowPadding = rowStride - pixelStride * w
        val full = Bitmap.createBitmap(w + rowPadding / pixelStride, h, Bitmap.Config.ARGB_8888)
        full.copyPixelsFromBuffer(buffer)
        image.close()

        val scale = max(w, h).toFloat() / targetWidth
        val sw = (w / scale).toInt().coerceAtLeast(16)
        val sh = (h / scale).toInt().coerceAtLeast(16)
        val small = Bitmap.createScaledBitmap(full, sw, sh, true)
        full.recycle()

        val pixels = IntArray(sw * sh)
        small.getPixels(pixels, 0, sw, 0, 0, sw, sh)
        small.recycle()

        FrameStore.update(pixels, sw, sh, scale)

        publishState()
    }

    private fun publishState() {
        val calibrating = CalibrationStore.isCalibrating
        var ball = CalibrationStore.ball
        val hole = CalibrationStore.hole

        // Track ball by its sampled color, keeping its position fresh after a shot.
        if (!calibrating && CalibrationStore.hasBallColor && ball != null && CalibrationStore.trackBall) {
            FrameStore.trackColor(CalibrationStore.ballColor, ball)?.let { tracked ->
                ball = tracked
                CalibrationStore.ball = tracked
            }
        }

        val trajectory = if (!calibrating && ball != null && hole != null) {
            listOf(ball, hole)
        } else emptyList()

        val label = when {
            calibrating -> ""
            ball == null || hole == null -> "Calibre la balle et le trou"
            else -> "Visée directe"
        }

        GameStateBus.publish(
            GameState(
                detected = ball != null || hole != null,
                ball = ball,
                hole = hole,
                trajectory = trajectory,
                screenWidth = 0, screenHeight = 0,
                label = label,
                calibrating = calibrating,
                prompt = CalibrationStore.promptText
            )
        )
    }

    override fun onDestroy() {
        runCatching { virtualDisplay?.release() }
        runCatching { reader?.close() }
        runCatching { projection?.stop() }
        virtualDisplay = null; reader = null; projection = null
        thread?.quitSafely(); thread = null
        FrameStore.clear()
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
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ctx.startForegroundService(i)
            else ctx.startService(i)
        }
        fun stop(ctx: Context) { ctx.stopService(Intent(ctx, CaptureService::class.java)) }
    }
}

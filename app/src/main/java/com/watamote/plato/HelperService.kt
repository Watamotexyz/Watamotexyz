package com.watamote.plato

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PointF
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.util.DisplayMetrics
import android.util.Log
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import com.watamote.plato.core.Frame
import com.watamote.plato.core.Plan
import com.watamote.plato.core.Pt
import com.watamote.plato.core.Scene
import com.watamote.plato.core.SceneDetector
import com.watamote.plato.core.ShotPlanner
import com.watamote.plato.ui.MainActivity

/**
 * Watches the screen; when "À votre tour" shows up it looks at the course once, without our own
 * drawing on it, and displays the recommended shot until the ball moves or the turn passes.
 */
class HelperService : Service() {

    private enum class Mode { WAITING, BUSY, SHOWING, ASK_BALL, ASK_HOLE }

    private val main = Handler(Looper.getMainLooper())
    private val thread = HandlerThread("plato-helper")
    private lateinit var worker: Handler
    private var projection: MediaProjection? = null
    private var capture: ScreenCapture? = null
    private var overlay: Overlay? = null
    private var screenWidth = 0
    private var screenHeight = 0

    // Everything below belongs to the worker thread.
    private var mode = Mode.WAITING
    private var turnStreak = 0
    private var goneStreak = 0
    private var badgeColor: Int? = null
    private var tappedColor: Int? = null
    private var ballHint: Pt? = null
    private var holeHint: Pt? = null
    private var previousWalls: BooleanArray? = null
    private var shownScene: Scene? = null
    private var shownPlan: Plan? = null
    private var shownOnOwnTurn = false
    private var showingMessage = false
    private var debug = false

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
        screenWidth = metrics.widthPixels
        screenHeight = metrics.heightPixels

        val manager = getSystemService(MediaProjectionManager::class.java)
        val granted = manager.getMediaProjection(code, data)
        granted.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() = stopSelf()
        }, main)
        projection = granted
        capture = ScreenCapture(granted, screenWidth, screenHeight, metrics.densityDpi, worker)
        overlay = Overlay(
            this, screenHeight,
            onTap = { worker.post { onBubbleTap() } },
            onLongPress = { worker.post { onBubbleLongPress() } },
            onScreenTap = { x, y -> worker.post { onScreenTap(x, y) } }
        )
        worker.post(tick)
        return START_NOT_STICKY
    }

    private val tick = object : Runnable {
        override fun run() {
            worker.postDelayed(this, TICK_MS)
            guarded { watch() }
        }
    }

    private fun watch() {
        if (mode != Mode.WAITING && mode != Mode.SHOWING) return
        val frame = capture?.grab() ?: return
        val turn = SceneDetector.detectTurn(frame)
        if (mode == Mode.WAITING) {
            turn?.ballColor?.let { badgeColor = it }
            // Other screens have blue buttons too: only a mini golf course counts.
            turnStreak = if (turn != null && SceneDetector.findArena(frame) != null) turnStreak + 1 else 0
            // Second attempt a few seconds later, in case the ball was still rolling.
            if (turnStreak == 2 || turnStreak == 8) analyze(askUser = false)
        } else {
            val scene = shownScene ?: return
            val ball = scene.ball
            val color = scene.ballColor
            val turnOver = shownOnOwnTurn && turn == null
            val ballMoved = ball != null && color != null && !SceneDetector.isBallAt(frame, ball, color)
            goneStreak = if (turnOver || ballMoved) goneStreak + 1 else 0
            if (goneStreak >= 2) reset()
        }
    }

    /** Clears our drawing, waits for the screen to repaint, then looks at the clean course. */
    private fun analyze(askUser: Boolean) {
        mode = Mode.BUSY
        showingMessage = false
        main.post {
            overlay?.setTouchable(false)
            overlay?.show(OverlayContent())
            overlay?.setBubbleVisible(false)
        }
        worker.postDelayed({
            val frame = capture?.grab()
            main.post { overlay?.setBubbleVisible(true) }
            if (frame == null) mode = Mode.WAITING
            else guarded { solve(frame, askUser) }
        }, SETTLE_MS)
    }

    private fun solve(frame: Frame, askUser: Boolean) {
        val turn = SceneDetector.detectTurn(frame)
        turn?.ballColor?.let { badgeColor = it }

        var scene = SceneDetector.detect(frame, badgeColor, ballHint, holeHint)
            ?: return if (askUser) message("Aucun terrain de mini golf détecté", frame.height * 0.9f) else reset()

        // A hole tapped on a previous map must not survive a map change.
        val walls = previousWalls
        if (holeHint != null && walls != null && differs(walls, scene.walls)) {
            holeHint = null
            scene = SceneDetector.detect(frame, badgeColor, ballHint, null) ?: return reset()
        }
        previousWalls = scene.walls

        // A custom ball skin does not follow the badge color: fall back to the one tapped earlier.
        if (scene.ball == null && tappedColor != null) {
            scene = SceneDetector.detect(frame, tappedColor, null, holeHint) ?: return reset()
        }
        if (ballHint != null) tappedColor = scene.ballColor

        val statusY = scene.arena.maxY + 30f
        if (scene.ball == null) {
            if (askUser) ask(Mode.ASK_BALL, "Touche ta balle")
            else message("Balle introuvable : touche le bouton +", statusY)
            return
        }
        if (scene.holes.isEmpty()) {
            if (askUser) ask(Mode.ASK_HOLE, "Touche le trou")
            else message("Trou introuvable : touche le bouton +", statusY)
            return
        }
        val plan = ShotPlanner.plan(scene) ?: return message("Pas de tir trouvé", statusY)

        ballHint = null
        shownScene = scene
        shownPlan = plan
        shownOnOwnTurn = turn != null
        goneStreak = 0
        showingMessage = false
        mode = Mode.SHOWING
        present(scene, plan)
    }

    private fun present(scene: Scene, plan: Plan) {
        val scale = screenWidth / Frame.WORK_WIDTH.toFloat()
        fun screen(p: Pt) = PointF(p.x * scale, p.y * scale)

        var status = if (plan.sinks) "Coup gagnant" else "Approche"
        if (plan.bounces > 0) status += " · ${plan.bounces} rebond(s)"
        if (plan.uncertainFrom >= 0) status += " · flèches : incertain"

        val content = OverlayContent(
            status = status,
            statusY = (scene.arena.maxY + 30f) * scale,
            ball = scene.ball?.let(::screen),
            ballRadius = scene.ballRadius * scale,
            holes = scene.holes.map(::screen),
            shot = plan.shot.map(::screen),
            sinks = plan.sinks,
            route = plan.route.map(::screen),
            uncertainFrom = plan.uncertainFrom,
            debug = if (debug) debugBitmap(scene) else null,
            debugScale = scale
        )
        main.post { overlay?.show(content) }
    }

    private fun message(text: String, frameY: Float) {
        mode = Mode.WAITING
        showingMessage = true
        val content = OverlayContent(status = text, statusY = frameY * screenWidth / Frame.WORK_WIDTH)
        main.post { overlay?.show(content) }
        worker.removeCallbacks(hideMessage)
        worker.postDelayed(hideMessage, MESSAGE_MS)
    }

    private val hideMessage = Runnable {
        if (showingMessage) {
            showingMessage = false
            main.post { overlay?.show(OverlayContent()) }
        }
    }

    private fun ask(question: Mode, prompt: String) {
        mode = question
        main.post {
            overlay?.show(OverlayContent(prompt = prompt))
            overlay?.setTouchable(true)
        }
    }

    private fun reset() {
        mode = Mode.WAITING
        turnStreak = 0
        goneStreak = 0
        ballHint = null
        showingMessage = false
        main.post {
            overlay?.setTouchable(false)
            overlay?.show(OverlayContent())
        }
    }

    private fun onBubbleTap() {
        when (mode) {
            Mode.BUSY -> Unit
            Mode.ASK_BALL, Mode.ASK_HOLE -> reset()
            else -> analyze(askUser = true)
        }
    }

    private fun onBubbleLongPress() {
        debug = !debug
        val scene = shownScene
        val plan = shownPlan
        if (mode == Mode.SHOWING && scene != null && plan != null) present(scene, plan)
        else if (mode == Mode.WAITING) analyze(askUser = true)
    }

    private fun onScreenTap(x: Float, y: Float) {
        val scale = screenWidth / Frame.WORK_WIDTH.toFloat()
        val point = Pt(x / scale, y / scale)
        when (mode) {
            Mode.ASK_BALL -> ballHint = point
            Mode.ASK_HOLE -> holeHint = point
            else -> return
        }
        analyze(askUser = true)
    }

    private fun differs(a: BooleanArray, b: BooleanArray) =
        a.size != b.size || a.indices.count { a[it] != b[it] } > a.size / 100

    private fun debugBitmap(scene: Scene): Bitmap {
        val pixels = IntArray(scene.width * scene.height) {
            when {
                scene.walls[it] -> Color.argb(120, 255, 0, 255)
                scene.obstacles[it] -> Color.argb(130, 255, 0, 0)
                scene.water[it] -> Color.argb(100, 0, 0, 160)
                scene.arrows[it] -> Color.argb(90, 255, 160, 0)
                else -> Color.TRANSPARENT
            }
        }
        return Bitmap.createBitmap(pixels, scene.width, scene.height, Bitmap.Config.ARGB_8888)
    }

    /** A bad frame must not take the whole overlay down in the middle of a game. */
    private inline fun guarded(block: () -> Unit) {
        try {
            block()
        } catch (e: RuntimeException) {
            Log.e("PlatoHelper", "analysis failed", e)
            reset()
        }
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
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val EXTRA_CODE = "result_code"
        private const val EXTRA_DATA = "data"
        private const val TICK_MS = 400L
        private const val SETTLE_MS = 350L
        private const val MESSAGE_MS = 4000L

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

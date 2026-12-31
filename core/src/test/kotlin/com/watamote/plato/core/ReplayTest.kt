package com.watamote.plato.core

import org.junit.Assume.assumeTrue
import org.junit.Test
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.roundToInt

/**
 * Replays real screenshots through the exact analyzer shipped in the app and writes annotated
 * images. Run with:
 * ./gradlew :core:test -Pplato.replay=/path/a.png,/path/b.png@B818F8 -Pplato.out=/some/dir
 */
class ReplayTest {
    @Test
    fun replay() {
        val inputs = System.getProperty("plato.replay").orEmpty().split(",").filter { it.isNotBlank() }
        assumeTrue("no screenshot given", inputs.isNotEmpty())
        val outDir = File(System.getProperty("plato.out").orEmpty().ifEmpty { "build/replay" }).apply { mkdirs() }

        for (input in inputs) {
            val parts = input.split("@")
            val file = File(parts[0])
            val image = ImageIO.read(file)
            val full = image.getRGB(0, 0, image.width, image.height, null, 0, image.width)
            val frame = Frame.downscale(full, image.width, image.height)
            val turn = SceneDetector.detectTurn(frame)
            val color = parts.getOrNull(1)?.let { it.toInt(16) or (0xff shl 24) } ?: turn?.ballColor
            val (scene, reading) = timed { SceneDetector.detect(frame, color) }
            val (plan, planning) = timed { scene?.let { ShotPlanner.plan(it) } }

            val scale = image.width / Frame.WORK_WIDTH.toFloat()
            println("== ${file.name}: read in $reading ms, planned in $planning ms")
            println("turn=${turn != null} badge=${turn?.ballColor?.let { Integer.toHexString(it) }}")
            println("arena=${scene?.arena?.let { "${it.minX},${it.minY}..${it.maxX},${it.maxY}" }}")
            println("ball=${scene?.ball?.full(scale)} holes=${scene?.holes?.map { it.full(scale) }}")
            println("portals=${scene?.portals?.map { it.full(scale) }} pushes=${scene?.pushes?.map { "%.0f".format(Math.toDegrees(kotlin.math.atan2(-it.y, it.x).toDouble())) }} ground=${scene?.ground}")
            println(
                "plan: ${plan?.ending} bounces=${plan?.bounces} chance=${plan?.chance} reach=${plan?.reach} " +
                    "force=${plan?.let { PowerModel().percentFor(scene!!.ground, it.reach) }?.roundToInt()}% " +
                    "path=${plan?.shot?.map { it.full(scale) }} uncertainFrom=${plan?.uncertainFrom}"
            )
            val aim = scene?.ball?.let { AimReader.read(frame, it) }
            val written = aim?.let { StrengthReader.read(Frame(image.width, image.height, full), scale, Pt(scene.ball!!.x * scale, scene.ball!!.y * scale), it.angle) }
            println("aim=${aim?.let { "%.1f deg %.0f%%".format(-Math.toDegrees(it.angle.toDouble()), ArrowScale().percent(it.tip)) }} written=$written" +
                " announcing=${scene?.let { SceneDetector.isAnnouncing(frame, it.arena) }}")
            if (scene == null) continue

            val g = image.createGraphics()
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            paint(g, scene.walls, scene.width, scale, Color(255, 0, 255, 110))
            paint(g, scene.obstacles, scene.width, scale, Color(255, 0, 0, 120))
            paint(g, BooleanArray(scene.carpets.size) { scene.carpets[it].toInt() != 0 }, scene.width, scale, Color(255, 160, 0, 80))
            paint(g, scene.water, scene.width, scale, Color(0, 0, 160, 90))
            scene.ball?.let { ring(g, it, scale, scene.ballRadius + 5, Color.GREEN) }
            scene.holes.forEach { ring(g, it, scale, 11f, Color.CYAN) }
            scene.portals.forEach { ring(g, it, scale, 15f, Color.MAGENTA) }
            if (plan != null) {
                g.stroke = BasicStroke(5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 10f, floatArrayOf(14f, 12f), 0f)
                g.color = Color.WHITE
                line(g, plan.next, scale)
                g.stroke = BasicStroke(8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
                g.color = Color.YELLOW
                line(g, plan.shot, scale)
                ring(g, plan.shot.last(), scale, 8f, Color.YELLOW)
            }
            g.dispose()
            ImageIO.write(image, "png", File(outDir, "replay_${file.nameWithoutExtension}.png"))
        }
    }

    private fun Pt.full(scale: Float) = "(${(x * scale).roundToInt()},${(y * scale).roundToInt()})"

    private fun paint(g: Graphics2D, mask: BooleanArray, width: Int, scale: Float, color: Color) {
        g.color = color
        for (i in mask.indices) {
            if (mask[i]) g.fillRect((i % width * scale).toInt(), (i / width * scale).toInt(), scale.roundToInt(), scale.roundToInt())
        }
    }

    private fun ring(g: Graphics2D, p: Pt, scale: Float, radius: Float, color: Color) {
        g.stroke = BasicStroke(5f)
        g.color = color
        val r = (radius * scale).toInt()
        g.drawOval((p.x * scale).toInt() - r, (p.y * scale).toInt() - r, 2 * r, 2 * r)
    }

    private fun line(g: Graphics2D, points: List<Pt>, scale: Float) {
        if (points.size < 2) return
        g.drawPolyline(
            IntArray(points.size) { (points[it].x * scale).toInt() },
            IntArray(points.size) { (points[it].y * scale).toInt() },
            points.size
        )
    }

    /** Best of three: the first run also pays for the compilation. */
    private fun <T> timed(work: () -> T): Pair<T, Long> {
        var best = Long.MAX_VALUE
        var result: T
        var runs = 0
        do {
            val started = System.nanoTime()
            result = work()
            best = minOf(best, (System.nanoTime() - started) / 1_000_000)
        } while (++runs < 3)
        return result to best
    }
}

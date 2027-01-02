package com.watamote.plato.core

import java.io.InputStream

/**
 * Reads pictures of made-up games before the real ones. On a phone, what never ran before is many
 * times slower than the rest, and the first advice would pay for that.
 */
object Rehearsal {
    val GAMES = listOf("four", "boxes", "golf", "words", "bankroll", "ocho", "domino", "chess", "draughts", "pool", "spelldown", "bubbles", "bowling")

    /** A whole screen of one of the [GAMES], as a PNG. */
    fun picture(game: String): InputStream = javaClass.getResourceAsStream("/rehearsal/$game.png")!!

    /**
     * @param sharp every pixel of the [picture]
     * @return whether everything could be read
     */
    fun read(game: String, sharp: Frame): Boolean {
        val f = Frame.downscale(sharp.pixels, sharp.width, sharp.height)
        val scale = sharp.width / f.width.toFloat()
        val turn = SceneDetector.detectTurn(f) ?: Turn(null, 223f, 92.5f)
        return when (game) {
            "four" -> FourDetector.findGrid(f)?.let { FourDetector.read(f, it, turn) } != null
            "boxes" -> BoxDetector.findGrid(f)?.let { BoxDetector.read(f, it, turn) }?.isSure == true
            "golf" -> SceneDetector.detect(f, turn.ballColor)?.takeIf { it.ball != null }?.let { ShotPlanner.plan(it) } != null
            "words" -> WordDetector.find(f)?.let { WordDetector.read(sharp, it.scaled(scale)) } != null
            "bankroll" -> BankrollDetector.findGrid(f)?.let { BankrollDetector.read(sharp, it.scaled(scale), BankrollDetector.findButtons(f, it).scaled(scale)) }?.offer != null
            "ocho" -> OchoDetector.find(f)?.let { OchoDetector.read(sharp, it.scaled(scale)) } != null
            "domino" -> DominoDetector.findBoard(f)?.let { DominoDetector.read(sharp, it.scaled(scale)) }?.isWhole == true
            "chess" -> ChessDetector.find(f)?.let { ChessDetector.read(sharp, ChessDetector.adjust(sharp, it.scaled(scale)), 0) }?.isSure == true
            "draughts" -> DraughtsDetector.find(f)?.let { DraughtsDetector.read(f, it) }?.unclear?.isEmpty() == true
            "bubbles" -> BayDetector.find(f)?.let { BayDetector.read(f, it) }?.isMoving == false
            "bowling" -> BowlingDetector.find(f)?.let { s ->
                val area = BowlingDetector.pinArea(s.lane, f.width)
                BowlingDetector.pins(part(sharp, Reduction(sharp.width, sharp.height).onScreen(area)), s.lane.from(area.left, area.top).scaled(scale))
            }?.size == Bowling.PINS
            "pool" -> PoolDetector.find(f)?.let { place ->
                val area = place.area(f.width, f.height)
                PoolDetector.read(part(sharp, Reduction(sharp.width, sharp.height).onScreen(area)), place.inside(area, scale))
            }?.aim != null
            else -> SpellDetector.find(f)?.let { SpellDetector.read(sharp, it.scaled(scale)) }?.all { it.isReady } == true &&
                SpellDetector.keyboard(sharp, scale) != null
        }
    }

    private fun part(f: Frame, a: Area) =
        Frame(a.width, a.height, IntArray(a.width * a.height) { f.pixels[(a.top + it / a.width) * f.width + a.left + it % a.width] })
}

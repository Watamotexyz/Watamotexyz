package com.watamote.plato

import android.graphics.PointF
import android.os.SystemClock
import android.util.Log
import kotlin.math.hypot

/**
 * Slides the finger over a word in place of a player whose fingers cannot do it, each time that they ask.
 * Nobody knows beforehand which way of touching the game takes: it tries them one after the other, looks at
 * whether the letters light up, and keeps the one that works.
 */
class Tracer(private val host: Host) {
    /** From the fastest to the slowest. @param millis for one letter, to begin with */
    enum class Way(val title: String, val millis: Long) {
        QUICK("tracé éclair", 24), SLIDE("glissé", SAMPLE_MS), HOLD("arrêt sur chaque lettre", 110), SLOW("glissé lent", 2 * SAMPLE_MS),
        TAPS("un appui par lettre", 60),
        /** Without anything of ours over the game. */
        BARE("glissé sans mon dessin", 2 * SAMPLE_MS);

        /** Android only tells the place of the finger from time to time: all the letters must be there at these moments. */
        val isSlide get() = this == SLIDE || this == SLOW || this == BARE
    }

    enum class End {
        /** Or given up, after several tries: there are always more words than time. */
        DONE,
        /** Another way comes next, or there is none left. */
        CHANGED
    }

    private var way = host.options.traceWay ?: Way.entries[0]
    private var isKnown = host.options.traceWay != null
    private val tried = HashSet<Way>()
    private var tile = way.millis
    /** Faster than that, some letters were missing. */
    private var fastest = FASTEST_MS
    private var tries = 0
    /** How many letters were missing at the best of them. */
    private var fewest = Int.MAX_VALUE

    private var sentAt = 0L
    private var nextAt = 0L
    @Volatile private var answer: Hand.Answer? = null
    /** The gesture that the answer is for. */
    @Volatile private var number = 0
    private var answeredAt = 0L
    /** The letters of the word that were lit since. */
    private val seen = HashSet<Int>()
    /** Those that still were from the word before. */
    private val old = HashSet<Int>()
    /** How long the finger stays on the last letter, to leave the time to see it. */
    private var stay = STAY_MS
    private val answers = IntArray(Hand.Answer.entries.size)
    private var hasReacted = false
    /** How many times in a row the gesture could not be done, which says nothing about the game. */
    private var undone = 0
    private var isAsleep = false

    var gaveUp = false
        private set

    /** Turned on by the user, and possible. */
    val isOn get() = host.options.helpsFingers && !gaveUp && Hand.isReady(host.context)
    val isBusy get() = sentAt != 0L

    /** What to tell about it under the word, or null. */
    val news: String?
        get() = when {
            !host.options.helpsFingers -> null
            Hand.state(host.context) == Hand.State.MISSING -> "Installe Plato Geste pour que je trace"
            Hand.state(host.context) == Hand.State.NOT_ALLOWED -> "Autorise Plato Geste pour que je trace"
            isAsleep -> "Plato Geste ne répond pas :\néteins puis rallume son autorisation"
            gaveUp -> (if (hasReacted) "Il manque toujours des lettres" else "${Way.entries.size} façons : Plato ne réagit pas") + "\n$count"
            isKnown -> null
            else -> "Essai ${way.ordinal + 1} sur ${Way.entries.size} : ${way.title}"
        }

    /** The answers of Android: when it did everything, it is the game that did not take it. */
    private val count
        get() = "Android : " + Hand.Answer.entries.filter { answers[it.ordinal] > 0 }.joinToString(", ") { "${answers[it.ordinal]} ${NAMES[it.ordinal]}" }

    /** Another round, or another try at the demand of the user. */
    fun start(again: Boolean) {
        sentAt = 0
        tries = 0
        fewest = Int.MAX_VALUE
        nextAt = SystemClock.uptimeMillis() + FIRST_MS
        // What was found does not hold any more once it was turned off and on, here or in the settings of the phone.
        if (!again && !(gaveUp && (!host.options.helpsFingers || !Hand.isReady(host.context)))) return
        gaveUp = false
        isAsleep = false
        undone = 0
        tried.clear()
        answers.fill(0)
        hasReacted = false
        isKnown = false
        way = Way.entries[0]
        tile = way.millis
        fastest = FASTEST_MS
    }

    /**
     * After each image.
     * @param lit the letters that are lit now
     * @param path those of the word
     */
    fun see(lit: List<Int>, path: List<Int>, time: Long): End? {
        if (sentAt == 0L) return null
        old.retainAll(lit.toSet())
        for (tile in lit) if (tile in path && tile !in old) seen.add(tile)
        val missing = path.filter { it !in seen && it !in old }
        val answer = answer
        if (answer == null) {
            if (time - sentAt > LOST_MS) this.answer = Hand.Answer.SILENT
            return null
        }
        if (answeredAt == 0L) answeredAt = time
        // The last images come a little after the gesture.
        if (missing.isNotEmpty() && time - answeredAt < IMAGES_MS) return null
        sentAt = 0
        nextAt = time + PAUSE_MS
        answers[answer.ordinal]++
        Log.d(TAG, "traced: $way, $tile ms, $answer, missing ${missing.size} of ${path.size}")
        val reacts = seen.isNotEmpty()
        if (reacts) hasReacted = true
        // When only the end is missing, it can also be the images that came too late: stays there longer.
        val canStay = answer == Hand.Answer.DONE && reacts && stay < LONGEST_STAY_MS &&
            missing.isNotEmpty() && missing == path.takeLast(missing.size)
        if (missing.isEmpty() && reacts) {
            tries = 0
            fewest = Int.MAX_VALUE
            undone = 0
            tried.clear()
            // What is told after the next search is only about that one.
            answers.fill(0)
            hasReacted = false
            if (!isKnown || host.options.traceWay != way) host.options.traceWay = way
            isKnown = true
            val next = if (way.isSlide) tile - SAMPLE_MS else maxOf(tile * 9 / 10, fastest)
            if (next in maxOf(fastest, if (way.isSlide) SAMPLE_MS else 0)..tile) tile = next
            // The phone may only have been busy.
            fastest = (fastest * 95 / 100).coerceAtLeast(FASTEST_MS)
            return End.DONE
        }
        if (!reacts && answer != Hand.Answer.DONE && ++undone < UNDONE) {
            // The finger of the player was there, or the phone had put Plato Geste to sleep.
            nextAt = time + UNDONE_MS
            return null
        }
        if (answer == Hand.Answer.SILENT) {
            isAsleep = true
            gaveUp = true
            return End.CHANGED
        }
        undone = 0
        if (canStay) {
            stay += MORE_STAY_MS
            return null
        }
        // As long as it gets better, it is worth going on.
        if (missing.size < fewest && reacts) tries = 0
        fewest = minOf(fewest, missing.size)
        tries++
        if (answer == Hand.Answer.DONE) {
            val slower = (if (way.isSlide) tile + SAMPLE_MS else tile * 3 / 2).coerceAtMost(SLOWEST_MS)
            if (reacts) fastest = if (way.isSlide) slower else minOf(tile * 5 / 4, slower)
            tile = slower
        }
        if (tries < if (isKnown || reacts) 3 else 2) return null
        tries = 0
        fewest = Int.MAX_VALUE
        if (isKnown && reacts) return End.DONE
        // That one does not work, or not any more.
        isKnown = false
        host.options.traceWay = null
        tried.add(way)
        val left = Way.entries.firstOrNull { it !in tried }
        if (left == null) gaveUp = true else way = left
        tile = way.millis
        fastest = FASTEST_MS
        return End.CHANGED
    }

    fun isReady(lit: List<Int>, time: Long) = isOn && !isBusy && time >= nextAt && (lit.isEmpty() || time > nextAt + DARK_MS)

    /**
     * @param points the middle of the letters, and [radius] how far they go around it, in pixels of the screen
     * @param lit the letters that are lit before
     */
    fun play(points: List<PointF>, radius: Float, lit: List<Int>) {
        sentAt = SystemClock.uptimeMillis()
        answeredAt = 0
        answer = null
        seen.clear()
        old.clear()
        old.addAll(lit)
        val mine = ++number
        val order = when (way) {
            Way.QUICK -> Hand.Order("walk", points, tile, hold = tile, stay = stay)
            // Android cancels what does not move at all.
            Way.HOLD -> Hand.Order("walk", points.flatMap { listOf(it, PointF(it.x + 2f, it.y)) }, tile, hold = HOLD_MS, stay = stay)
            Way.TAPS -> Hand.Order("tap", points, tile)
            Way.SLIDE, Way.SLOW, Way.BARE -> slide(points, radius)
        }
        host.ui { touch(order, way == Way.BARE) { if (mine == number) answer = it } }
    }

    /**
     * Android moves the finger at the same speed all along, and tells where it is every [SAMPLE_MS]. So each letter
     * gets as much of the way as the others, with a small turn on those that are closer: it is there at that moment.
     */
    private fun slide(points: List<PointF>, radius: Float): Hand.Order {
        val legs = points.zipWithNext { a, b -> hypot(b.x - a.x, b.y - a.y) }
        val longest = (legs.maxOrNull() ?: 0f) + radius * 0.1f
        val all = arrayListOf(points[0])
        fun turn(at: PointF, length: Float) {
            var left = length
            while (left > 1f) {
                val aside = minOf(left / 2, radius * 0.5f)
                all.add(PointF(at.x + aside, at.y))
                all.add(at)
                left -= 2 * aside
            }
        }
        // The slow ones also stay on the first letter.
        val waits = way != Way.SLIDE
        if (waits) turn(points[0], longest)
        for (i in 1 until points.size) {
            all.add(points[i])
            turn(points[i], longest - legs[i - 1])
        }
        // To leave the time to see that all the letters are lit.
        turn(points.last(), longest)
        return Hand.Order("slide", all, tile * (points.size + if (waits) 1 else 0))
    }

    private companion object {
        const val TAG = "PlatoHelper"
        val NAMES = listOf("gestes faits", "annulés", "refusés", "sans réponse de Plato Geste")
        const val UNDONE = 4
        const val UNDONE_MS = 600L
        const val SAMPLE_MS = 100L
        const val SLOWEST_MS = 300L
        /** About one image of the game for each letter. */
        const val FASTEST_MS = 16L
        const val HOLD_MS = 200L
        const val STAY_MS = 60L
        const val MORE_STAY_MS = 30L
        const val LONGEST_STAY_MS = 180L
        const val FIRST_MS = 300L
        const val PAUSE_MS = 30L
        /** From the end of a gesture to its last images. */
        const val IMAGES_MS = 250L
        /** How long letters can stay lit after a word. */
        const val DARK_MS = 400L
        const val LOST_MS = 12_000L
    }
}

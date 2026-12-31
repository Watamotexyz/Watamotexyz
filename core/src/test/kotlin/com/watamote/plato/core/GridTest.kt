package com.watamote.plato.core

import org.junit.Assert.assertArrayEquals
import org.junit.Test
import java.util.Random

class GridTest {
    /** The packed version must give exactly what the distances say, edges included. */
    @Test
    fun morphologyFollowsTheDistances() {
        val random = Random(7)
        for ((w, h) in listOf(1 to 1, 5 to 9, 63 to 12, 64 to 12, 65 to 12, 128 to 7, 150 to 40, 360 to 30)) {
            for (density in listOf(0.002, 0.03, 0.4, 0.97, 1.0)) {
                val mask = BooleanArray(w * h) { random.nextDouble() < density }
                val near = Grid.distance(mask, w, h)
                val far = Grid.distance(BooleanArray(w * h) { !mask[it] }, w, h)
                for (limit in listOf(0, 1, 3, 4, 6, 9, 12, 16, 17, 18, 19)) {
                    assertArrayEquals("$w x $h, $density, $limit", BooleanArray(w * h) { near[it] <= limit }, Grid.within(mask, w, h, limit))
                }
                for (radius in 1..4) {
                    val grown = BooleanArray(w * h) { near[it] <= radius * 3 }
                    val eroded = BooleanArray(w * h) { far[it] > radius * 3 }
                    assertArrayEquals(grown, Grid.dilate(mask, w, h, radius))
                    assertArrayEquals(eroded, Grid.erode(mask, w, h, radius))
                    assertArrayEquals(Grid.erode(grown, w, h, radius), Grid.close(mask, w, h, radius))
                    assertArrayEquals(Grid.dilate(eroded, w, h, radius), Grid.open(mask, w, h, radius))
                }
            }
        }
    }
}

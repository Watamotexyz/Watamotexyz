package com.watamote.plato.core

import org.junit.Assert.assertTrue
import org.junit.Test
import javax.imageio.ImageIO

class RehearsalTest {
    @Test
    fun readsEachPicture() {
        for (game in Rehearsal.GAMES) {
            val image = Rehearsal.picture(game).use { ImageIO.read(it) }
            assertTrue(game, Rehearsal.read(game, Frame(image.width, image.height, image.getRGB(0, 0, image.width, image.height, null, 0, image.width))))
        }
    }
}

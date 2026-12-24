package fr.shadeleo.petvalues

import kotlin.test.*

class PlacementTest {
    private val game = Box(123, 0, 2217, 1080)

    /** Le téléphone réduit les jeux : l'image est plus petite que la fenêtre, mais les values doivent tomber au même endroit. */
    @Test fun imageReduiteParLeTelephone() {
        for (percent in 30..100) {
            val place = assertNotNull(placeOnScreen(game.width * percent / 100, game.height * percent / 100, game, false), "$percent %")
            assertEquals(game, place.screen)
            assertEquals(Box(0, 0, game.width * percent / 100, game.height * percent / 100), place.part)
        }
    }

    @Test fun tailleQuiChangeRefusee() {
        assertNull(placeOnScreen(2340, 1080, game, false)) // encore l'ancienne taille
        assertNull(placeOnScreen(1080, 2217, game, false)) // en pleine rotation
        assertNull(placeOnScreen(0, 0, game, false))
    }

    @Test fun ecranEntierCoupeAuJeu() {
        assertEquals(Placement(game, game), placeOnScreen(2340, 1080, game, true))
        assertEquals(Box(0, 0, 1170, 1080), placeOnScreen(2340, 1080, Box(-10, 0, 1180, 1080), true)?.part)
        assertNull(placeOnScreen(2340, 1080, Box(3000, 0, 500, 500), true))
    }

    @Test fun petitTremblementIgnore() {
        val boxes = (0..11).map { Box(it % 4 * 110, it / 4 * 110, 100, 100) }
        val shaken = boxes.map { Box(it.x + 1, it.y - 1, 101, 100) }
        assertTrue(settled(boxes, shaken))
        assertTrue(settled(boxes, boxes.dropLast(3)))
        assertTrue(settled(boxes, boxes + Box(0, 330, 100, 100)))
        assertFalse(settled(boxes, boxes.map { it.copy(y = it.y + 30) }))
        assertFalse(settled(emptyList(), boxes))
        assertEquals(boxes, shaken.map { steady(it, boxes) })
    }
}

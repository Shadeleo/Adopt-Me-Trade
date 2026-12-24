package fr.shadeleo.petvalues

import kotlin.test.*

/** Le bandeau sur petit écran : toujours visible, jamais sur les cases, ni sur Accepter et Refuser, ni sur le sac. */
class PhoneBannerTest {
    private fun meets(a: Box, b: Box) = a.x < b.right && b.x < a.right && a.y < b.bottom && b.y < a.bottom

    @Test fun toujoursVisibleSurTelephone() {
        for ((w, h) in listOf(2340 to 1080, 2400 to 1080, 1280 to 720, 2992 to 1344, 2560 to 1600, 2048 to 1536)) for (share in 14..24) for (high in 18..30) {
            val screen = Box(0, 0, w, h)
            val side = minOf(w * share / 100, h * 50 / 100)
            val width = side * 257 / 100
            val trade = Box((w - width) / 2, h * high / 100, width, side)
            val place = assertNotNull(phoneBanner(trade, screen), "$w x $h, $share, $high")
            assertTrue(place.x >= 0 && place.y >= 0 && place.right <= w && place.bottom <= h, "$w x $h $trade $place")
            assertFalse(meets(place, trade), "cases : $trade $place")
            assertFalse(meets(place, Box(trade.x, trade.bottom, trade.width, trade.width * 15 / 100)), "boutons : $trade $place")
            assertTrue(place.width >= trade.width * 0.44, "trop petit : $trade $place")
        }
    }

    @Test fun neCouvreJamaisLeSac() {
        val screen = Box(0, 0, 2340, 1080)
        val trade = Box(540, 270, 1262, 491)
        for (y in 0..500 step 20) for (high in 300..900 step 50) {
            val bag = Box(480, y, 1380, high)
            val place = phoneBanner(trade, screen, bag) ?: continue
            assertFalse(meets(place, bag) || meets(place, trade) || place.y < 0 || place.bottom > 1080, "$bag $place")
        }
        assertNotNull(phoneBanner(trade, screen, Box(480, 110, 1380, 850)))
    }
}

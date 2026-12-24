package fr.shadeleo.petvalues

import kotlin.math.abs
import kotlin.test.*

class ScrollTrackerTest {
    private fun bag(y: Int) = (0 until 9).map { SlotValue(Box(100 + it % 3 * 120, y + it / 3 * 120, 110, 110), 1.0, null, null, id = "pet$it") }
    private val ms = 1_000_000L

    @Test fun `les etiquettes sont la ou le sac sera`() {
        val tracker = ScrollTracker()
        for (i in 0..20) tracker.update(bag(500 - i * 20), i * 16 * ms)
        // 20 pixels toutes les 16 ms, affiché 40 ms plus tard : 50 pixels, visés un peu court.
        assertTrue(abs(tracker.ahead(20 * 16 * ms + 40 * ms) + 42.5) < 1.5)
    }

    @Test fun `un jeu a 30 images par seconde lu a 60 reste regulier`() {
        val tracker = ScrollTracker()
        for (i in 0..30) { tracker.update(bag(800 - i / 2 * 20), i * 16 * ms); if (i > 8) assertTrue(tracker.ahead(i * 16 * ms + 32 * ms) in -32.0..-8.0) }
    }

    @Test fun `au repos rien ne tremble`() {
        val tracker = ScrollTracker()
        for (i in 0..20) { tracker.update(bag(500), i * 16 * ms); assertEquals(0.0, tracker.ahead(i * 16 * ms + 40 * ms)) }
        assertFalse(tracker.moving)
    }

    @Test fun `apres un arret net elles se reposent vite`() {
        val tracker = ScrollTracker()
        for (i in 0..10) tracker.update(bag(500 - i * 20), i * 16 * ms)
        for (i in 11..15) tracker.update(bag(300), i * 16 * ms)
        assertEquals(0.0, tracker.ahead(15 * 16 * ms + 40 * ms))
    }

    @Test fun `sans nouvelle image elles reviennent a la derniere place sure`() {
        val tracker = ScrollTracker()
        for (i in 0..10) tracker.update(bag(500 - i * 20), i * 16 * ms)
        assertEquals(0.0, tracker.ahead(160 * ms + 200 * ms))
    }

    @Test fun `un sac different ne donne aucun elan`() {
        val tracker = ScrollTracker()
        for (i in 0..10) tracker.update(bag(500 - i * 20), i * 16 * ms)
        tracker.update(bag(100).map { it.copy(id = "autre" + it.id) }, 176 * ms)
        assertEquals(0.0, tracker.ahead(200 * ms))
    }
}

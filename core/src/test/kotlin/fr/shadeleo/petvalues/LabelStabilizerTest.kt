package fr.shadeleo.petvalues

import kotlin.test.*

class LabelStabilizerTest {
    private fun slot(i: Int, value: Double? = null, dy: Int = 0) = SlotValue(Box(i * 160, dy, 152, 152), value, null, null)
    private fun reading(vararg slots: SlotValue) = Reading(slots.toList(), null, Box(0, 0, 900, 600))
    private fun LabelStabilizer.count(r: Reading?) = update(r)?.labels?.size

    @Test fun unPetCacheNEffacePasLesAutres() {
        val s = LabelStabilizer()
        val all = reading(slot(0), slot(1), slot(2), slot(3))
        assertEquals(0, s.count(all))
        assertEquals(4, s.count(all))
        val hidden = reading(slot(0), slot(1), slot(2))
        assertFalse(s.doubtful)
        assertEquals(4, s.count(hidden))
        assertTrue(s.doubtful) // à relire tout de suite
        assertEquals(4, s.count(hidden))
        assertEquals(3, s.count(hidden)) // resté caché : seule son étiquette part
        assertFalse(s.doubtful)
    }

    @Test fun lectureRateeSansClignotement() {
        val s = LabelStabilizer()
        val r = reading(slot(0), slot(1))
        s.update(r); s.update(r)
        assertEquals(2, s.count(null))
        assertEquals(2, s.count(r))
        s.update(null); s.update(null)
        assertNull(s.update(null))
        assertEquals(0, s.count(r))
    }

    @Test fun defilementEffaceToutDeSuite() {
        val s = LabelStabilizer()
        s.update(reading(slot(0), slot(1))); s.update(reading(slot(0), slot(1)))
        assertEquals(0, s.count(reading(slot(0, dy = 40), slot(1, dy = 40))))
        assertEquals(2, s.count(reading(slot(0, dy = 40), slot(1, dy = 40))))
    }

    @Test fun valueConnueNeRedevientPasInconnueUnInstant() {
        val s = LabelStabilizer()
        s.update(reading(slot(0, 5.0))); s.update(reading(slot(0, 5.0)))
        assertEquals(5.0, s.update(reading(slot(0)))!!.labels[0].value)
        assertEquals(7.0, s.update(reading(slot(0, 7.0)))!!.labels[0].value)
    }
}

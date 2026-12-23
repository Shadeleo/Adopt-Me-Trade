package fr.shadeleo.petvalues

import kotlin.test.*

class TradeSummaryTest {
    private val fr = Badges(fly = true, ride = true)
    private fun reading(mine: List<Pair<String?, Double?>>, theirs: List<Pair<String?, Double?>>): Reading {
        fun slots(all: List<Pair<String?, Double?>>, side: Boolean) = all.mapIndexed { i, (name, value) ->
            SlotValue(Box(i * 100 + if (side) 0 else 1000, 0, 90, 90), value, null, fr, name, side)
        }
        return Reading(slots(mine, true) + slots(theirs, false), evaluateTrade(mine.map { it.second }, theirs.map { it.second }), Box(0, 0, 1500, 500))
    }
    private fun summary(mine: List<Double?>, theirs: List<Double?>) =
        reading(mine.map { "x" to it }, theirs.map { "y" to it }).summary(ValueSystem.SHARK)!!

    @Test fun perdantAvecUneIdee() {
        val s = summary(listOf(100.0, 20.0), listOf(100.0))
        assertEquals(listOf("Tu perds", "20 (17 %)", "120", "100"), listOf(s.title, s.gap, s.mine, s.theirs))
        assertEquals("Demande 20 de plus", s.hint)
        assertEquals("Frost : 0,35 contre 0,29", s.other)
        assertEquals("Demande 500 de plus", summary(listOf(501.0), listOf(1.0)).hint)
    }

    @Test fun inconnuNeDonneJamaisUnFauxTotal() {
        val s = summary(listOf(10.0), listOf(5.0, null))
        assertEquals(listOf("Incomplet", "", "10", "5 + ?", ""), listOf(s.title, s.gap, s.mine, s.theirs, s.other))
        assertNull(s.share)
        assertEquals("1 objet sans value connue", s.hint)
    }

    @Test fun inconnuMaisPerteDejaCertaine() {
        val lose = summary(listOf(100.0, null), listOf(60.0))
        assertEquals(Verdict.INCOMPLETE, lose.verdict)
        assertEquals("Tu donnes déjà au moins 40 de trop", lose.hint)
        // Jamais l'inverse : l'autre pourrait compter sur un pet mal lu.
        assertEquals("1 objet sans value connue", summary(listOf(60.0), listOf(100.0, null)).hint)
        assertEquals("1 objet sans value connue", summary(listOf(100.0, null), listOf(98.0)).hint)
    }

    @Test fun debutDuTrade() {
        assertEquals("En attente", summary(emptyList(), emptyList()).title)
        assertEquals("L'autre n'a encore rien mis", summary(listOf(3.0), emptyList()).hint)
        assertNull(Reading(emptyList(), null, Box(0, 0, 1, 1)).summary(ValueSystem.SHARK))
    }

    @Test fun alerteSiUnPetEstRetire() {
        val watch = TradeWatch()
        val full = reading(emptyList(), listOf("Bat" to 9.0, "Cow" to 1.0))
        val less = reading(emptyList(), listOf("Cow" to 1.0))
        assertNull(watch.update(full, 0)); assertNull(watch.update(full, 600))
        assertNull(watch.update(less, 700), "une lecture ratée ne suffit pas")
        assertNull(watch.update(full, 760)); assertNull(watch.update(full, 1400))
        watch.update(less, 2000)
        assertEquals("L'autre a retiré Bat Fly Ride", watch.update(less, 2600))
        assertEquals("L'autre a retiré Bat Fly Ride", watch.update(less, 14_000))
        assertNull(watch.update(less, 14_700))
        // Un ajout, ou un pet devenu illisible, n'est pas un retrait.
        watch.update(full, 15_000); assertNull(watch.update(full, 15_600))
        val blurred = reading(emptyList(), listOf(null to null, "Cow" to 1.0))
        watch.update(blurred, 16_000); assertNull(watch.update(blurred, 16_600))
        assertNull(watch.update(null, 17_000))
    }

    @Test fun totalStableMalgreUneLectureRatee() {
        val good = reading(listOf("a" to 10.0), listOf("b" to 10.0))
        val bad = reading(listOf("a" to 10.0), listOf(null to null))
        val stabilizer = LabelStabilizer()
        assertTrue(stabilizer.update(good)!!.settling)
        assertFalse(stabilizer.update(good)!!.settling)
        assertEquals(Verdict.FAIR, stabilizer.update(bad)!!.trade!!.verdict)
        repeat(3) { stabilizer.update(bad) }
        assertEquals(Verdict.INCOMPLETE, stabilizer.update(bad)!!.trade!!.verdict)
    }

    @Test fun ceQueJePeuxEncoreAjouter() {
        fun room(mine: List<Double?>, theirs: List<Double?>) = reading(mine.map { "x" to it }, theirs.map { "y" to it }).room()
        assertEquals(listOf(Fit.GOOD, Fit.CLOSE, Fit.BAD), listOf(5.0, 5.8, 6.5).map(room(listOf(5.0), listOf(10.0))!!::of))
        // Trade déjà négatif, même si l'autre n'a rien mis : tout est rouge.
        assertEquals(Fit.BAD, room(listOf(10.5), emptyList())!!.of(0.04))
        assertEquals(Fit.BAD, room(listOf(10.0, null), listOf(2.0))!!.of(0.04))
        assertNull(room(listOf(1.0, null), listOf(2.0)), "un de tes pets est inconnu")
        assertEquals(2.0, room(emptyList(), listOf(2.0, null))!!.left)
        assertNull(room(emptyList(), emptyList()))
        assertEquals(-3.0, room(listOf(8.0), listOf(5.0, null))!!.left) // l'objet inconnu de l'autre ne compte pas
    }

    @Test fun leTradeEstRetenuPendantLeSac() {
        val memory = TradeMemory()
        val trade = reading(listOf("a" to 8.0), listOf("b" to 10.0))
        val bag = Reading(emptyList(), null, Box(0, 0, 1, 1))
        assertNull(memory.update(bag, 0))
        assertNull(memory.update(trade, 1000))
        assertNull(memory.update(null, 1500))
        assertEquals(trade, memory.update(bag, 2000))
        assertEquals(trade, memory.update(bag, 4000)); assertEquals(trade, memory.update(bag, 6000))
        val more = reading(listOf("a" to 8.0), listOf("b" to 13.0))
        assertEquals(more, memory.update(bag.copy(behind = more), 6100), "trade visible à côté du sac")
        assertNull(memory.update(null, 7000))
        assertNull(memory.update(bag, 9000), "sac rouvert longtemps après : plus de trade")
    }

    @Test fun couleurSelonLaValue() {
        val levels = listOf(0.0, 0.3, 1.0, 5.0, 10.0, 200.0, 7000.0).map(::valueLevel)
        assertEquals(levels.sorted(), levels)
        assertEquals(0.0, levels.first()); assertEquals(1.0, levels[3]); assertTrue(levels[1] > 0.2, "les petites values se distinguent"); assertEquals(1.0, levels.last())
        assertEquals(listOf("0,36", "1,75", "12,5", "694", "1018", "0,0018", "?"), listOf(0.36, 1.75, 12.46, 694.2, 1018.0, 0.0018, null).map(::shortAmount))
    }
}

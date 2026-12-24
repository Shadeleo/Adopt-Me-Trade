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
        assertEquals(trade, memory.update(bag.copy(behind = more), 6050), "une seule lecture ne suffit pas")
        assertEquals(more, memory.update(bag.copy(behind = more.copy()), 6100), "trade visible à côté du sac")
        assertNull(memory.update(null, 7000))
        assertNull(memory.update(bag, 9600), "sac rouvert longtemps après : plus de trade")
    }

    @Test fun unEcranImmobileNOubliePasLeTrade() {
        val memory = TradeMemory()
        val trade = reading(listOf("a" to 8.0), listOf("b" to 5.0))
        val bag = Reading(emptyList(), null, Box(0, 0, 1, 1))
        memory.update(trade, 0)
        assertEquals(trade, memory.update(bag, 30_000), "trade resté longtemps ouvert sans bouger")
        assertEquals(trade, memory.update(bag, 90_000), "une minute dans le sac sans défiler")
        memory.update(null, 91_000); assertTrue(memory.waiting)
        memory.update(null, 94_000); assertFalse(memory.waiting)
    }

    @Test fun leSacNEffaceJamaisLesValuesDuTrade() {
        val trade = reading(listOf("a" to 8.0), listOf("b" to 10.0))
        val lost = reading(listOf(null to null), listOf(null to null))
        val bag = Reading(emptyList(), null, Box(0, 0, 1, 1))
        val memory = TradeMemory()
        memory.update(trade, 0)
        memory.update(lost, 300) // le sac glisse par-dessus
        assertEquals(trade, memory.update(bag, 600), "« ? contre ? » ne remplace pas des values lues")
        repeat(5) { assertEquals(trade, memory.update(bag.copy(behind = lost.copy()), 700L + it * 100)) }
        val moved = reading(listOf("a" to 8.0), listOf("b" to 99.0)).copy(area = Box(400, 0, 700, 500))
        repeat(5) { assertEquals(trade, memory.update(bag.copy(behind = moved.copy()), 1300L + it * 100), "trade coupé") }
        assertEquals(2.0, memory.update(bag, 1900)!!.room()!!.left)
        // De retour sur le trade, un objet vraiment inconnu finit par être accepté, et un retrait l'est tout de suite.
        memory.update(lost, 2000); memory.update(lost, 2000 + TradeMemory.HIDING)
        assertEquals(lost, memory.update(bag, 3600))
        val removed = reading(listOf("a" to 8.0), emptyList())
        memory.update(trade, 3700); memory.update(removed, 3800)
        assertEquals(removed, memory.update(bag, 3900))
    }

    @Test fun borduresRouges() {
        val lose = reading(listOf("a" to 10.0, "c" to null), listOf("b" to 5.0))
        assertEquals(listOf(Fit.BAD, Fit.BAD, null), lose.labels.map { lose.fit(it, null) })
        val win = reading(listOf("a" to 5.0), listOf("b" to 10.0))
        assertTrue(win.labels.all { win.fit(it, null) == null })
        // Un objet inconnu en face peut tout changer : pas de rouge.
        val doubt = reading(listOf("a" to 10.0), listOf("b" to 5.0, null to null))
        assertTrue(doubt.labels.all { doubt.fit(it, null) == null })
        val bag = Reading(listOf(4.0, 5.8, 20.0, null).map { SlotValue(Box(0, 0, 9, 9), it, null, fr) }, null, Box(0, 0, 9, 9))
        assertEquals(listOf(Fit.GOOD, Fit.CLOSE, Fit.BAD, null), bag.labels.map { bag.fit(it, win.room()) })
        assertTrue(bag.labels.all { bag.fit(it, null) == null }, "sans trade, pas de bordure")
    }

    @Test fun laRoueNeTournePasSansFin() {
        val searching = Searching()
        val r = reading(listOf("a" to 1.0, null to null), emptyList())
        assertTrue(searching.update(r, 0)!!.labels[1].searching)
        val late = searching.update(r, Searching.LONG)!!
        assertTrue(late.labels[1].unsure); assertFalse(late.labels[1].searching); assertFalse(late.labels[0].unsure)
        searching.update(null, 2100)
        assertTrue(searching.update(r, 2200)!!.labels[1].searching)
    }

    @Test fun bandeauJamaisSurLeTrade() {
        val screen = Box(0, 0, 1920, 1080)
        for (y in 0..700 step 7) {
            val trade = Box(400, y, 1000, 380)
            bannerPlace(trade, screen)?.let { assertTrue(it.y >= 0 && it.bottom <= y, "$y $it") }
            for (bagY in 0..700 step 50) bannerPlace(trade, screen, Box(500, bagY, 800, 380))?.let { assertTrue(it.bottom <= minOf(y, bagY), "$y $bagY $it") }
        }
        val spot = BannerSpot()
        val r = reading(listOf("a" to 1.0), listOf("b" to 1.0)).copy(area = Box(400, 300, 1000, 380))
        assertEquals(r.area, spot.update(r, null).trade)
        assertEquals(r.area, spot.update(r.copy(area = Box(400, 430, 1000, 250)), null).trade, "haut du trade caché : il ne descend pas dedans")
        val bag = Reading(emptyList(), null, Box(500, 350, 800, 380))
        assertEquals(BannerSpot.Spot(r.area, bag.area), spot.update(bag, r))
        val away = r.copy(area = Box(700, 500, 1000, 380))
        assertEquals(away.area, spot.update(away, null).trade, "fenêtre déplacée")
    }

    /** Le fond du trade, du même gris, dépasse à gauche du sac : la grille du sac est quand même trouvée. */
    @Test fun sacDevantLeTrade() {
        fun load(name: String) = javax.imageio.ImageIO.read(java.io.File("src/test/resources/$name.png"))
        val trade = load("trade-accepte")
        val missed = mutableListOf<String>()
        for (name in listOf("inventaire-chapeau", "sac-vehicules")) for (x in listOf(100, 330, 550)) for (scale in listOf(1.0, 0.75, 0.64, 0.56, 0.535, 0.53)) {
            val out = java.awt.image.BufferedImage((1920 * scale).toInt(), (1200 * scale).toInt(), 1)
            out.createGraphics().apply {
                setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR)
                color = java.awt.Color(90, 140, 190); fillRect(0, 0, out.width, out.height); scale(scale, scale)
                drawImage(trade, 300, 250, null); drawImage(load(name), 300 + x, 340, null); dispose()
            }
            val seen = detectScreen(Frame(out.width, out.height, out.getRGB(0, 0, out.width, out.height, null, 0, out.width)))
            val grid = (seen as? GameScreen.Inventory)?.grid
            if (grid?.columns?.size != 4) missed += "$name x=$x taille=$scale : ${seen?.javaClass?.simpleName} ${seen?.area} ${grid?.columns}"
        }
        assertEquals(emptyList(), missed)
    }

    @Test fun tradeCacheParLeSac() {
        val image = javax.imageio.ImageIO.read(java.io.File("src/test/resources/trade-accepte.png"))
        fun frame(cover: Boolean): Frame {
            val out = java.awt.image.BufferedImage(image.width, image.height, 1)
            out.createGraphics().apply { drawImage(image, 0, 0, null); if (cover) { color = java.awt.Color(0xF2F2F2); fillRect(out.width / 3, out.height / 3, out.width / 3, out.height) }; dispose() }
            return Frame(out.width, out.height, out.getRGB(0, 0, out.width, out.height, null, 0, out.width))
        }
        val blank = Appraiser(null, PetLibrary(emptyList()))
        assertNotNull(blank.readTrade(frame(false)), "trade entier")
        assertNull(blank.readTrade(frame(true)), "trade à moitié caché")
    }

    @Test fun couleurSelonLaValue() {
        val levels = listOf(0.0, 0.3, 1.0, 5.0, 10.0, 200.0, 7000.0).map(::valueLevel)
        assertEquals(levels.sorted(), levels)
        assertEquals(0.0, levels.first()); assertEquals(1.0, levels[3]); assertTrue(levels[1] > 0.2, "les petites values se distinguent"); assertEquals(1.0, levels.last())
        assertEquals(listOf("0,36", "1,75", "12,5", "694", "1018", "0,0018", "?"), listOf(0.36, 1.75, 12.46, 694.2, 1018.0, 0.0018, null).map(::shortAmount))
    }
}

package fr.shadeleo.petvalues

import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.test.*

class VisionTest {
    private fun frame(name: String): Frame {
        val image = ImageIO.read(javaClass.getResource("/$name.png"))
        return Frame(image.width, image.height, image.getRGB(0, 0, image.width, image.height, null, 0, image.width))
    }
    private fun enlarge(f: Frame, factor: Int) = Frame(f.width * factor, f.height * factor,
        IntArray(f.pixels.size * factor * factor) { f.pixels[it / (f.width * factor) / factor * f.width + it % (f.width * factor) / factor] })

    private fun Slot.letters() = badges?.let(::letters) ?: "?"
    private fun letters(badges: Badges) = buildString {
        if (badges.growth == Growth.MEGA) append('M')
        if (badges.growth == Growth.NEON) append('N')
        if (badges.fly) append('F')
        if (badges.ride) append('R')
    }

    private val tradeLeft = "MFR NFR MFR MFR MFR FR MFR MFR FR MFR MFR MR".split(" ")
    // Image floue : les pastilles de la girafe et du singe (4e et 5e cases) sont trop peu nettes : « ? » plutôt qu'une lecture fausse.
    private val inventory = "MFR MFR MFR ? ? NFR FR MFR NFR R MFR".split(" ")

    @Test fun trade() {
        val trade = assertIs<GameScreen.Trade>(detectScreen(frame("trade")))
        assertEquals(tradeLeft, trade.left.map { it.letters() })
        assertEquals(listOf(""), trade.right.map { it.letters() })
    }

    @Test fun tradeGrisDuJeuActuel() {
        val trade = assertIs<GameScreen.Trade>(detectScreen(frame("trade-gris")))
        assertEquals(listOf(""), trade.left.map { it.letters() })
        assertEquals(emptyList(), trade.right)
    }

    @Test fun tradeAccepteParLAutre() { // une grande coche verte recouvre son côté
        for (f in listOf(frame("trade-accepte"), frame("trade-accepte").halved())) {
            val trade = assertIs<GameScreen.Trade>(detectScreen(f))
            assertEquals(1 to 1, trade.left.size to trade.right.size)
        }
    }

    @Test fun tradeSousUneFicheEtUneBulle() { // et une lettre du pseudo touche le cadre
        for (f in listOf(frame("trade-bulles"), frame("trade-bulles").halved())) {
            val trade = assertIs<GameScreen.Trade>(detectScreen(f))
            assertEquals(listOf("" to false), trade.left.map { it.letters() to it.covered })
            assertEquals(listOf(true), trade.right.map { it.covered })
        }
    }

    @Test fun inventaireActuel() {
        val full = frame("inventaire-gris")
        for ((f, size) in listOf(full to 152, full.halved() to 76)) {
            val screen = assertIs<GameScreen.Inventory>(detectScreen(f))
            println("inventaire actuel : " + screen.slots.joinToString { "${it.box.x},${it.box.y},${it.box.width} ${it.letters()}" })
            assertTrue(screen.petsTab)
            // Ni le « + », ni la case vide, ni les cases cachées par l'infobulle.
            assertEquals(8, screen.slots.size)
            assertTrue(screen.slots.all { abs(it.box.width - size) <= 3 })
            assertEquals(setOf(""), screen.slots.map { it.letters() }.toSet())
        }
    }

    @Test fun chapeauVioletNEstPasUnMega() {
        val bag = assertIs<GameScreen.Inventory>(detectScreen(frame("inventaire-chapeau")))
        assertEquals(List(8) { "" }, bag.slots.map { it.letters() })
    }

    @Test fun inventaire() {
        val screen = assertIs<GameScreen.Inventory>(detectScreen(frame("inventaire")))
        assertTrue(screen.petsTab)
        assertEquals(inventory, screen.slots.map { it.letters() })
    }

    @Test fun grandEcran() {
        val trade = assertIs<GameScreen.Trade>(detectScreen(enlarge(frame("trade"), 2)))
        assertEquals(tradeLeft, trade.left.map { it.letters() })
    }

    @Test fun ecranSansInventaire() {
        assertNull(detectScreen(Frame(400, 300, IntArray(120_000) { 0xFFFFFF })))
        assertNull(detectScreen(Frame(400, 300, IntArray(120_000))))
    }

    @Test fun memePetDansLeMemeEcran() {
        val f = frame("trade")
        val prints = assertIs<GameScreen.Trade>(detectScreen(f)).left.map { Fingerprint.of(f, it.box) }
        val doubles = mapOf(3 to 6, 4 to 7, 5 to 8)
        for (i in prints.indices) {
            val sorted = prints.indices.filter { it != i }.sortedBy { prints[i].distance(prints[it]) }
            println("trade $i -> " + sorted.take(3).joinToString { "$it:%.1f".format(prints[i].distance(prints[it])) })
            doubles[i]?.let { assertEquals(it, sorted[0]) }
        }
    }

    @Test fun memePetEntreInventaireEtTrade() {
        val t = frame("trade"); val i = frame("inventaire")
        val trade = assertIs<GameScreen.Trade>(detectScreen(t)).left.map { Fingerprint.of(t, it.box) }
        val inv = assertIs<GameScreen.Inventory>(detectScreen(i)).slots.map { Fingerprint.of(i, it.box) }
        // inventaire -> trade : Shadow Dragon, Bat Dragon, dragon rouge
        val same = mapOf(0 to setOf(5, 8), 1 to setOf(1), 6 to setOf(2))
        val nearest = inv.map { print -> trade.indices.minBy { print.distance(trade[it]) } }
        inv.forEachIndexed { n, print -> println("inv $n -> ${nearest[n]} %.1f".format(print.distance(trade[nearest[n]]))) }
        same.forEach { (n, expected) -> assertTrue(nearest[n] in expected, "case $n -> ${nearest[n]}") }
    }

    /** Vrai trade vide : le reflet qui passe sur le « + » n'est pas un pet. */
    @Test fun refletSurLeBoutonPlus() {
        val trade = assertIs<GameScreen.Trade>(detectScreen(frame("trade-reflet")))
        assertTrue(trade.left.isEmpty() && trade.right.isEmpty(), "$trade")
    }
}

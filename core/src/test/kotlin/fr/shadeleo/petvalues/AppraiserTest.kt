package fr.shadeleo.petvalues

import javax.imageio.ImageIO
import kotlin.test.*

class AppraiserTest {
    private fun frame(name: String): Frame {
        val image = ImageIO.read(javaClass.getResource("/$name.png"))
        return Frame(image.width, image.height, image.getRGB(0, 0, image.width, image.height, null, 0, image.width))
    }

    private val trade = frame("trade")
    private val inventory = frame("inventaire")
    private val slots = (detectScreen(trade) as GameScreen.Trade).let { it.left + it.right }

    /** Values inventées : chaque pet du trade, toutes variantes, vaut son rang + 1. */
    private fun appraiser(known: Collection<Int>): Appraiser {
        val pets = known.map { i ->
            PetEntry("$i", "Pet $i", values = Growth.entries.flatMap { growth ->
                listOf(true, false).flatMap { fly -> listOf(true, false).map { ride ->
                    VariantValue(growth, fly, ride, ValueSystem.SHARK, i + 1.0) } }
            })
        }
        return Appraiser(PetDatabase("test", 0, pets), PetLibrary(known.map { "$it" to Fingerprint.of(trade, slots[it].box) }))
    }

    @Test fun tradeCompletEtDoublons() {
        val reading = appraiser(listOf(0, 1, 2, 3, 4, 5, 9, 10, 11, 12)).read(trade)!!
        assertEquals(listOf(1.0, 2.0, 3.0, 4.0, 5.0, 6.0, 4.0, 5.0, 6.0, 10.0, 11.0, 12.0, 13.0), reading.labels.map { it.value })
        assertEquals(TradeResult(69.0, 13.0, Verdict.LOSE), reading.trade)
    }

    @Test fun unPetInconnuRendLeTradeIncomplet() {
        val reading = appraiser((0..12) - 12 - listOf(6, 7, 8)).read(trade)!!
        assertNull(reading.labels.last().value)
        assertEquals(Verdict.INCOMPLETE, reading.trade?.verdict)
    }

    @Test fun inventaireReconnuDepuisLeTrade() {
        val values = appraiser(listOf(0, 1, 2, 3, 4, 5, 9, 10, 11, 12)).read(inventory)!!.labels.map { it.value }
        // Seuls Shadow Dragon, Bat Dragon et le dragon rouge sont aussi dans le trade.
        assertEquals(listOf(6.0, 2.0, null, null, null, null, 3.0, null, null, null, null), values)
    }

    @Test fun variantSansValueInconnue() {
        val pet = PetEntry("0", "A", values = listOf(VariantValue(system = ValueSystem.SHARK, value = 9.0)))
        val library = PetLibrary(listOf("0" to Fingerprint.of(trade, slots[0].box)))
        assertNull(Appraiser(PetDatabase("test", 0, listOf(pet)), library).read(trade)!!.labels[0].value)
    }

    @Test fun petsTropRessemblantsInconnus() {
        val print = Fingerprint.of(trade, slots[0].box)
        assertNull(PetLibrary(listOf("a" to print, "b" to print)).identify(print))
        assertEquals("a", PetLibrary(listOf("a" to print, "a" to print)).identify(print))
    }

    @Test fun valueGardeeSousUneFiche() {
        val f = frame("trade-bulles")
        val box = (detectScreen(f) as GameScreen.Trade).right[0].box
        val pet = PetEntry("geist", "Caramelgeist", values = listOf(VariantValue(system = ValueSystem.SHARK, value = 2.0)))
        val library = PetLibrary(listOf("geist" to Fingerprint.of(f, box)))
        fun theirs(a: Appraiser, g: Frame) = a.read(g)!!.labels.last().value
        assertNull(theirs(Appraiser(PetDatabase("", 0, listOf(pet)), library), f)) // un badge est peut-être caché
        // La même case, sans la fiche : ses cadres sont recopiés depuis la grille de gauche.
        val clear = f.pixels.copyOf()
        for (y in 95 until 604) for (x in 926 until 1390) clear[y * f.width + x] =
            f.pixels[(if (y in 575..604) y - 164 else y) * f.width + (if (x < 1290) x - 716 - (if (x < 1116) 0 else 0) else 20)]
        for (y in 99 until 268) for (x in 926 until 1116) clear[y * f.width + x] = f.pixels[y * f.width + (x + 164 - 716)]
        for (y in 111 until 263) for (x in 926 until 940) clear[y * f.width + x] = f.pixels[120 * f.width + 795]
        for (y in 99 until 268) for (x in 940 until 952) clear[y * f.width + x] = f.pixels[300 * f.width + 230]
        val appraiser = Appraiser(PetDatabase("", 0, listOf(pet)), library)
        assertEquals(2.0, theirs(appraiser, Frame(f.width, f.height, clear)))
        assertEquals(2.0, theirs(appraiser, f))
    }
}

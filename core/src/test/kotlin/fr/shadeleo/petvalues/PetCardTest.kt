package fr.shadeleo.petvalues

import javax.imageio.ImageIO
import kotlin.test.*

class PetCardTest {
    private fun frame(name: String): Frame {
        val image = ImageIO.read(javaClass.getResource("/$name.png"))
        return Frame(image.width, image.height, image.getRGB(0, 0, image.width, image.height, null, 0, image.width))
    }

    @Test fun ficheDuJeu() {
        val f = frame("trade-bulles")
        val card = assertNotNull(findCard(f))
        assertTrue(card.name.x in 1060..1076 && card.name.right in 1354..1372, "${card.name}")
        val trade = detectScreen(f) as GameScreen.Trade
        val picture = Fingerprint.of(f, card.picture)
        val same = picture.distance(Fingerprint.of(f, trade.right[0].box))
        val other = picture.distance(Fingerprint.of(f, trade.left[0].box))
        println("fiche : même pet %.1f, autre pet %.1f".format(same, other))
        assertTrue(same < 10 && other > 44)
    }

    @Test fun pasDeFiche() {
        for (name in listOf("trade", "trade-gris", "trade-accepte", "inventaire", "inventaire-chapeau")) assertNull(findCard(frame(name)), name)
    }

    @Test fun nomsLusALEcran() {
        val database = PetDatabase("", 0, listOf("Cat", "Bat", "Red Panda", "Caramelgeist", "Skele-Rex", "Black Panther", "Neon Tetra", "Shadow Dragon", "Shadow Dragon Ducky").map { PetEntry(it, it, values = emptyList()) })
        fun read(text: String) = database.fromScreen(text).singleOrNull()?.name
        assertEquals("Caramelgeist", read("Caramelgeist"))
        assertEquals("Caramelgeist", read("Carame1geist"))
        assertEquals("Skele-Rex", read("Skele Rex"))
        assertEquals("Red Panda", read("Neon Red Panda"))
        assertEquals("Neon Tetra", read("Neon Tetra"))
        assertEquals(listOf("Shadow Dragon", "Shadow Dragon Ducky"), database.fromScreen("Shadow Dragon").map { it.name }, "nom sur deux lignes : on ne choisit pas au hasard")
        assertNull(read("Rat")); assertNull(read("")); assertNull(read("Healing Apple"))
    }
}

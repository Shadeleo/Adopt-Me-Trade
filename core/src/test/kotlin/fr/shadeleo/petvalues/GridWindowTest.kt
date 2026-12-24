package fr.shadeleo.petvalues

import kotlin.test.*

class GridWindowTest {
    private fun grid(name: String): Grid {
        val image = javax.imageio.ImageIO.read(javaClass.getResource("/$name"))
        val frame = Frame(image.width, image.height, image.getRGB(0, 0, image.width, image.height, null, 0, image.width))
        return (detectScreen(frame) as GameScreen.Inventory).grid!!
    }

    /** Le dernier pet visible s'efface à 628 sur cette image, et le cadre finit à 640. */
    @Test fun `la partie visible s'arrete avant le cadre du bas`() = assertTrue(grid("inventaire-gris.png").window.bottom in 618..630)

    @Test fun `le haut et les cotes ne changent pas`() = grid("sac-vehicules.png").run { assertEquals(listOf(zone.x, zone.y, zone.width), listOf(window.x, window.y, window.width)) }
}

package fr.shadeleo.petvalues.desktop

import fr.shadeleo.petvalues.*
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.test.*

class LabelsTest {
    /** Values inventées, uniquement pour juger le rendu. */
    private val samples = listOf(0.36, null, 5.5, 12.5, null, 1018.0, 1.75, 4.8, 0.04)

    @Test fun apercus() {
        for (name in listOf("trade", "inventaire", "inventaire-gris", "trade-accepte")) {
            val image = ImageIO.read(File("../core/src/test/resources/$name.png"))
            val frame = Frame(image.width, image.height, image.getRGB(0, 0, image.width, image.height, null, 0, image.width))
            fun slots(f: Frame) = when (val screen = detectScreen(f)) {
                is GameScreen.Trade -> screen.left + screen.right
                is GameScreen.Inventory -> screen.slots
                null -> emptyList()
            }
            val before = slots(frame)
            val g = image.createGraphics()
            before.forEachIndexed { i, slot -> if (samples[i % samples.size] == null) drawMark(g, slot.box, if (i % 2 == 0) 3 else null) else drawLabel(g, slot.box, samples[i % samples.size], narrow = slot.badges.let { it == null || it.growth != Growth.NORMAL && it.fly && it.ride }); if (i % 3 == 0 && (detectScreen(frame) as? GameScreen.Inventory)?.grid != null) drawBorder(g, slot.box, Fit.entries[i / 3 % 3]) }
            (detectScreen(frame) as? GameScreen.Trade)?.let { drawFrame(g, tradePanel(it.area), frameColor(Verdict.FAIR)) }
            g.dispose()
            File("build/popup").mkdirs()
            ImageIO.write(image, "png", File("build/popup/etiquettes-$name.png"))
            // Nos étiquettes seront visibles dans la capture suivante : elles ne doivent rien changer.
            val after = Frame(image.width, image.height, image.getRGB(0, 0, image.width, image.height, null, 0, image.width))
            assertTrue(before.isNotEmpty())
            val again = slots(after)
            assertEquals(before.map { it.badges }, again.map { it.badges })
            before.zip(again).forEach { (a, b) ->
                assertTrue(abs(a.box.x - b.box.x) <= 3 && abs(a.box.y - b.box.y) <= 3, "${a.box} -> ${b.box}")
            }
        }
    }
}

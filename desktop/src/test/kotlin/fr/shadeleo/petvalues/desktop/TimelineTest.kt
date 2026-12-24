package fr.shadeleo.petvalues.desktop

import java.awt.GraphicsEnvironment
import java.awt.Robot
import fr.shadeleo.petvalues.*
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.*

/** Outil de réglage : suit la détection dans le temps sur le vrai jeu, avec l'accord du joueur. */
@EnabledIfEnvironmentVariable(named = "PETVALUES_TIMELINE", matches = ".+")
class TimelineTest {
    @Test fun suivre() {
        val area = allScreens().first()
        val folder = File(System.getenv("PETVALUES_TIMELINE")).apply { mkdirs() }
        val deadline = System.currentTimeMillis() + 55_000
        var seen = 0
        var saved = 0
        var previous = ""
        while (System.currentTimeMillis() < deadline && seen < 30) {
            val t0 = System.nanoTime()
            val frame = area.capture()
            val t1 = System.nanoTime()
            val screen = detectScreen(frame)
            val t2 = System.nanoTime()
            if (screen != null || seen > 0) seen++
            val text = when (screen) {
                null -> "rien"
                is GameScreen.Trade -> "trade " + (screen.left + screen.right).joinToString { "${it.box.x},${it.box.y},${it.box.width}" }
                is GameScreen.Inventory -> "inv onglet ${screen.petsTab} " + screen.slots.joinToString { "${it.box.x},${it.box.y},${it.box.width}" }
            }
            println("capture ${(t1 - t0) / 1_000_000} ms, lecture ${(t2 - t1) / 1_000_000} ms : $text")
            if (seen > 0 && text != previous && saved < 4) {
                val image = BufferedImage(frame.width, frame.height, BufferedImage.TYPE_INT_RGB)
                image.setRGB(0, 0, frame.width, frame.height, frame.pixels, 0, frame.width)
                ImageIO.write(image, "png", File(folder, "t${saved++}.png"))
            }
            previous = text
            if (seen == 0) Thread.sleep(500)
        }
        if (saved == 0) area.capture().let { frame ->
            val image = BufferedImage(frame.width, frame.height, BufferedImage.TYPE_INT_RGB)
            image.setRGB(0, 0, frame.width, frame.height, frame.pixels, 0, frame.width)
            ImageIO.write(image, "png", File(folder, "t0.png"))
        }
    }
}

private fun allScreens(): List<ScreenArea> = GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices.map {
    val config = it.defaultConfiguration
    ScreenArea(Robot(it), config.bounds, config.defaultTransform.scaleX)
}

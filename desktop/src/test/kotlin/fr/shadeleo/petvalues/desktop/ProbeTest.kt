package fr.shadeleo.petvalues.desktop

import fr.shadeleo.petvalues.*
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.*

/** Outil de réglage : lit une fois le vrai jeu, à lancer seulement avec l'accord du joueur. */
@EnabledIfEnvironmentVariable(named = "PETVALUES_PROBE", matches = ".+")
class ProbeTest {
    @Test fun lireLeJeu() {
        System.getenv("PETVALUES_FILE")?.let { path ->
            val image = ImageIO.read(File(path))
            val frame = Frame(image.width, image.height, image.getRGB(0, 0, image.width, image.height, null, 0, image.width))
            val start = System.nanoTime()
            println("fichier : ${detectScreen(frame)} en ${(System.nanoTime() - start) / 1_000_000} ms")
            return
        }
        assertTrue(robloxIsRunning(), "Roblox n'est pas ouvert")
        val area = allScreens().first()
        var frame = area.capture()
        // Attend l'ouverture d'un panneau : beaucoup de bleu clair ou de blanc apparaît d'un coup.
        fun light(f: Frame) = (f.pixels.indices step 97).count { i ->
            val p = f.pixels[i]
            (p and 255) > 225 && (p shr 8 and 255) > 215
        }
        val before = light(frame)
        val deadline = System.currentTimeMillis() + (System.getenv("PETVALUES_WAIT_MS") ?: "0").toLong()
        while (System.currentTimeMillis() < deadline) {
            Thread.sleep(1500)
            frame = area.capture()
            if (detectScreen(frame) != null || light(frame) - before > frame.pixels.size / 97 / 12) {
                Thread.sleep(1500)
                frame = area.capture()
                break
            }
        }
        val image = BufferedImage(frame.width, frame.height, BufferedImage.TYPE_INT_RGB)
        image.setRGB(0, 0, frame.width, frame.height, frame.pixels, 0, frame.width)
        ImageIO.write(image, "png", File(System.getenv("PETVALUES_PROBE")))
        val start = System.nanoTime()
        val screen = detectScreen(frame)
        println("${frame.width}x${frame.height} echelle ${area.scale}, ${(System.nanoTime() - start) / 1_000_000} ms")
        when (screen) {
            null -> println("rien")
            is GameScreen.Trade -> { println("trade"); (screen.left + listOf(null) + screen.right).forEach(::println) }
            is GameScreen.Inventory -> { println("inventaire onglet ${screen.petsTab}"); screen.slots.forEach(::println) }
        }
    }
}

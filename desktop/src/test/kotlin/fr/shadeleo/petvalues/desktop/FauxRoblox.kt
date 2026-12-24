package fr.shadeleo.petvalues.desktop

import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import java.awt.Dimension
import java.awt.Graphics
import java.awt.Graphics2D
import java.io.File
import java.util.concurrent.TimeUnit
import javax.imageio.ImageIO
import javax.swing.JComponent
import javax.swing.JFrame
import javax.swing.SwingUtilities
import kotlin.test.*

/** Une fenêtre ordinaire qui montre un sac, lancée par un programme au nom du jeu. Une ligne reçue : elle se réduit. */
object FauxRoblox {
    @JvmStatic fun main(args: Array<String>) {
        val shot = ImageIO.read(File(args[0]))
        lateinit var window: JFrame
        SwingUtilities.invokeAndWait {
            val view = object : JComponent() {
                override fun paintComponent(graphics: Graphics) {
                    val g = graphics.create() as Graphics2D
                    val scale = g.transform.scaleX
                    g.color = java.awt.Color(90, 140, 190); g.fillRect(0, 0, width, height)
                    g.scale(1 / scale, 1 / scale); g.drawImage(shot, 40, 40, null); g.dispose()
                }
            }
            view.preferredSize = Dimension(900, 560)
            window = JFrame("Roblox").apply { contentPane = view; pack(); setLocation(150, 120); isAlwaysOnTop = true; isVisible = true }
        }
        println("pret")
        readlnOrNull()
        SwingUtilities.invokeAndWait { window.state = JFrame.ICONIFIED }
        Thread.sleep(20_000)
        kotlin.system.exitProcess(0)
    }
}

/** L'app ne voit que Roblox, et seulement quand il est devant. À lancer avec une copie de Java nommée comme le jeu. */
@EnabledIfEnvironmentVariable(named = "PETVALUES_FAUX_ROBLOX", matches = ".+")
class SeulementRobloxTest {
    /** Un clic dans la fenêtre la met devant, comme le ferait le joueur ; Windows ne laisse pas un programme le faire seul. */
    private fun click() {
        val mouse = java.awt.MouseInfo.getPointerInfo().location
        java.awt.Robot().apply {
            Thread.sleep(600); mouseMove(400, 400)
            mousePress(java.awt.event.InputEvent.BUTTON1_DOWN_MASK); mouseRelease(java.awt.event.InputEvent.BUTTON1_DOWN_MASK)
            Thread.sleep(400); mouseMove(mouse.x, mouse.y)
        }
    }

    @Test fun devantCacheReduitFerme() {
        val game = GameWindow()
        val process = ProcessBuilder(System.getenv("PETVALUES_FAUX_ROBLOX"), "--enable-preview", "--enable-native-access=ALL-UNNAMED", "-cp", System.getProperty("java.class.path"),
            FauxRoblox::class.java.name, File("../core/src/test/resources/inventaire-chapeau.png").absolutePath).redirectError(ProcessBuilder.Redirect.INHERIT).start()
        try {
            assertEquals("pret", process.inputStream.bufferedReader().readLine())
            click()
            val area = assertNotNull(game.area(), "le jeu est devant")
            println("jeu ${area.bounds} x${area.scale} coin ${area.corner}")
            assertSame(area, game.area())
            assertTrue(area.bounds.width in 890..900 && area.bounds.height in 550..560, "le contenu seul, sans la barre de titre")
            val seen = assertNotNull(fr.shadeleo.petvalues.detectScreen(area.capture()), "le sac est lu dans la fenêtre")
            assertTrue(showsRoblox(area, seen.area))
            // Le jeu passe derrière une autre app : plus rien, tout de suite.
            val notepad = ProcessBuilder(File(System.getenv("PETVALUES_FAUX_ROBLOX")).resolveSibling("javaw.exe").path, "-cp", System.getProperty("java.class.path"), "--enable-preview", "--enable-native-access=ALL-UNNAMED",
                FauxRoblox::class.java.name, File("../core/src/test/resources/inventaire-chapeau.png").absolutePath).start()
            try {
                notepad.inputStream.bufferedReader().readLine(); click()
                assertNull(game.area(), "une autre app est devant, même si elle montre un sac")
                assertFalse(showsRoblox(area, seen.area))
            } finally { notepad.destroyForcibly().waitFor(5, TimeUnit.SECONDS) }
            click()
            assertEquals(area.bounds, assertNotNull(game.area(), "l'autre app est fermée").bounds)
            process.outputStream.apply { write('\n'.code); flush() }
            Thread.sleep(900)
            assertNull(game.area(), "réduit")
        } finally { process.destroyForcibly().waitFor(5, TimeUnit.SECONDS) }
        assertNull(game.area(), "fermé")
    }
}

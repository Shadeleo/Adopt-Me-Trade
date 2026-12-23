package fr.shadeleo.petvalues.desktop

import fr.shadeleo.petvalues.*
import java.awt.Point
import java.awt.Rectangle
import java.awt.event.MouseEvent
import java.awt.image.BufferedImage
import java.io.File
import java.util.prefs.Preferences
import javax.imageio.ImageIO
import javax.swing.JComponent
import javax.swing.SwingUtilities
import kotlin.test.*

class PopupTest {
    private val prefs = Preferences.userRoot().node("fr/shadeleo/petvalues-test")
    @AfterTest fun clean() = prefs.removeNode()

    private fun mouse(target: JComponent, id: Int, screen: Point) {
        val origin = target.locationOnScreen
        val pressed = if (id == MouseEvent.MOUSE_RELEASED) 0 else MouseEvent.BUTTON1_DOWN_MASK
        target.dispatchEvent(MouseEvent(target, id, 0, pressed, screen.x - origin.x, screen.y - origin.y,
            screen.x, screen.y, 1, false, MouseEvent.BUTTON1))
    }

    @Test fun clicsDeplacementEtMemoire() = SwingUtilities.invokeAndWait {
        val controller = PopupController(prefs, canHide = true)
        val popup = controller.popup
        try {
            val start = controller.window.location
            val grab = Point(start.x + 32, start.y + 32)
            mouse(popup.bubble, MouseEvent.MOUSE_PRESSED, grab)
            mouse(popup.bubble, MouseEvent.MOUSE_DRAGGED, Point(grab.x + 60, grab.y + 40))
            mouse(popup.bubble, MouseEvent.MOUSE_RELEASED, Point(grab.x + 60, grab.y + 40))
            assertEquals(Point(start.x + 60, start.y + 40), controller.window.location)
            assertFalse(controller.expanded, "déplacer la bulle ne doit pas l'ouvrir")

            popup.bubble.doClick(0)
            assertTrue(controller.expanded)
            popup.toggle.doClick(0)
            assertFalse(controller.enabled)
            var quit = false
            controller.onQuit = { quit = true }
            controller.show(false)
            assertFalse(controller.window.isVisible)
            popup.quit.doClick(0)
            assertTrue(quit)
        } finally { controller.window.dispose() }

        val again = PopupController(prefs, canHide = true)
        try {
            assertFalse(again.enabled)
            assertFalse(again.window.isVisible)
            again.show(true)
            assertTrue(again.window.isVisible)
            assertEquals(prefs.getInt("x", -1), again.bubblePlace.x)
        } finally { again.window.dispose() }
    }

    /** Près d'un bord, ouvrir puis fermer le panneau ne déplace jamais la bulle. */
    @Test fun laBulleRevientASaPlace() = SwingUtilities.invokeAndWait {
        val screen = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.defaultConfiguration.bounds
        for ((x, y) in listOf(screen.width - 64 to 100, 0 to 0, screen.width - 64 to screen.height - 64, 5 to screen.height - 70, screen.width / 2 to 300)) {
            prefs.putInt("x", screen.x + x); prefs.putInt("y", screen.y + y)
            val controller = PopupController(prefs, canHide = true)
            try {
                val start = controller.bubblePlace
                assertEquals(Point(screen.x + x, screen.y + y), start)
                repeat(2) {
                    controller.expand(true)
                    assertTrue(screen.contains(controller.window.bounds), "panneau entier dans l'écran : ${controller.window.bounds}")
                    controller.expand(false)
                    assertEquals(start, controller.bubblePlace)
                }
            } finally { controller.window.dispose() }
        }
    }

    @Test fun uneSeuleApp() {
        val home = java.nio.file.Files.createTempDirectory("app")
        try {
            val old = java.nio.file.Files.createDirectories(home.resolve("ancien"))
            java.nio.file.Files.writeString(old.resolve("mes-values.json"), "[]")
            val folder = dataFolder(home, old)
            assertTrue(java.nio.file.Files.exists(folder.resolve("mes-values.json")))
            val one = OnlyOne(folder); val two = OnlyOne(folder)
            assertTrue(one.first); assertFalse(two.first)
            assertFalse(one.called()); two.callFirst(); assertTrue(one.called()); assertFalse(one.called())
            two.close(); one.close()
        } finally { home.toFile().deleteRecursively() }
    }

    @Test fun sansIconeOnNePeutPasLePerdre() = SwingUtilities.invokeAndWait {
        prefs.putBoolean("visible", false)
        val controller = PopupController(prefs, canHide = false)
        try {
            controller.show(false)
            assertTrue(controller.window.isVisible)
        } finally { controller.window.dispose() }
    }

    @Test fun images() {
        fun trade(mine: List<Double?>, theirs: List<Double?>) = Reading(
            mine.map { SlotValue(Box(0, 0, 1, 1), it, null, null, mine = true) } + theirs.map { SlotValue(Box(0, 0, 1, 1), it, null, null, mine = false) },
            evaluateTrade(mine, theirs), Box(0, 0, 1, 1)).summary(ValueSystem.SHARK)
        SwingUtilities.invokeAndWait {
            val popup = Popup(PopupActions())
            val states = mapOf(
                "message" to PopupState(message = "Clique sur un pet", editing = true), "frost" to PopupState(system = ValueSystem.FROST),
                "gagne" to PopupState(trade = trade(listOf(95.0), listOf(120.0))),
                "perd" to PopupState(trade = trade(listOf(1234.5), listOf(120.25))),
                "equitable" to PopupState(trade = trade(listOf(100.0), listOf(102.0)), system = ValueSystem.FROST, banner = false),
                "incomplet" to PopupState(trade = trade(listOf(100.0), listOf(102.0, null))),
                "attente" to PopupState(), "desactive" to PopupState(enabled = false),
            )
            val sheet = BufferedImage(4 * 640, 2 * 680, BufferedImage.TYPE_INT_RGB)
            val g = sheet.createGraphics().apply { color = java.awt.Color(0x6FA8DC); fillRect(0, 0, 2560, 1360); scale(2.0, 2.0) }
            popup.bubble.size = popup.bubble.preferredSize
            states.values.forEachIndexed { i, state ->
                popup.update(state)
                val part = g.create(i % 4 * 320 + 6, i / 4 * 340 + 6, 310, 330)
                popup.panel.paint(part); part.translate(0, 262); popup.bubble.paint(part); part.dispose()
            }
            File("build/popup").mkdirs()
            ImageIO.write(sheet, "png", File("build/popup/popup.png"))
        }
    }

    @Test fun icone() { assertTrue(ImageIO.write(appIcon(256), "png", File("build/icone.png"))) }

    @Test fun resteDansLEcran() {
        val screens = listOf(Rectangle(0, 0, 1920, 1080))
        assertEquals(Point(1640, 830), keepOnScreen(Rectangle(1900, 1060, 280, 250), screens))
        assertEquals(Point(0, 200), keepOnScreen(Rectangle(-2000, 200, 64, 64), screens))
        assertEquals(Point(500, 300), keepOnScreen(Rectangle(500, 300, 64, 64), screens))
    }
}

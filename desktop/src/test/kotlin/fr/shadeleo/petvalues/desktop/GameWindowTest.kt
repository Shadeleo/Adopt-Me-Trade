package fr.shadeleo.petvalues.desktop

import fr.shadeleo.petvalues.Box
import java.awt.Rectangle
import kotlin.test.*

class GameWindowTest {
    @Test fun seulementLeJeu() {
        assertTrue(isRobloxPlayer("C:\\Users\\a\\AppData\\Local\\Roblox\\Versions\\version-1\\RobloxPlayerBeta.exe"))
        for (other in listOf("C:\\x\\RobloxStudioBeta.exe", "C:\\x\\RobloxCrashHandler.exe", "C:\\RobloxPlayerBeta.exe\\faux.exe", "C:\\x\\RobloxPlayerBeta.exe.exe", "C:\\x\\chrome.exe", ""))
            assertFalse(isRobloxPlayer(other), other)
    }

    @Test fun resteDansLaFenetreDuJeu() {
        val screen = Box(0, 0, 2560, 1440); val java = Rectangle(0, 0, 2048, 1152)
        assertEquals(java, insideScreen(screen, screen, java, 1.25))
        // Une fenêtre au milieu : jamais un pixel de plus que le jeu, même avec un écran à 125 %.
        val game = Box(101, 53, 1203, 805)
        val zone = assertNotNull(insideScreen(game, screen, java, 1.25))
        assertTrue(zone.x * 1.25 >= game.x && zone.y * 1.25 >= game.y && zone.maxX * 1.25 <= game.right && zone.maxY * 1.25 <= game.bottom)
        // Agrandie, elle dépasse un peu de l'écran. Presque sortie, ou réduite : rien.
        assertEquals(java, insideScreen(Box(-8, -8, 2576, 1456), screen, java, 1.25))
        assertNull(insideScreen(Box(2500, 100, 1200, 800), screen, java, 1.25))
        assertNull(insideScreen(Box(0, 0, 0, 0), screen, java, 1.25))
    }

    @Test fun deuxiemeEcran() {
        val zone = insideScreen(Box(2660, 100, 800, 600), Box(2560, 0, 1920, 1080), Rectangle(2560, 0, 1920, 1080), 1.0)
        assertEquals(Rectangle(2660, 100, 800, 600), zone)
    }
}

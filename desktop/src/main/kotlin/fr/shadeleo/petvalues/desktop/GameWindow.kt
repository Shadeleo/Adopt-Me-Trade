package fr.shadeleo.petvalues.desktop

import fr.shadeleo.petvalues.Box
import java.awt.GraphicsEnvironment
import java.awt.Point
import java.awt.Rectangle
import java.awt.Robot
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/** Le programme du jeu, au nom exact : Roblox Studio ou un programme au nom proche ne comptent pas. */
internal fun isRobloxPlayer(command: String) = command.substringAfterLast('\\').equals("RobloxPlayerBeta.exe", ignoreCase = true)

internal fun touches(a: Box, b: Box) = a.x < b.right && b.x < a.right && a.y < b.bottom && b.y < a.bottom

/** La partie de [game] visible sur l'écran [screen], en coordonnées Java. Tout est en vrais pixels, sauf [java] et le résultat. */
internal fun insideScreen(game: Box, screen: Box, java: Rectangle, scale: Double): Rectangle? {
    val left = ceil((maxOf(game.x, screen.x) - screen.x) / scale).toInt(); val right = floor((minOf(game.right, screen.right) - screen.x) / scale).toInt()
    val top = ceil((maxOf(game.y, screen.y) - screen.y) / scale).toInt(); val bottom = floor((minOf(game.bottom, screen.bottom) - screen.y) / scale).toInt()
    if (right - left < 200 || bottom - top < 150) return null
    return Rectangle(java.x + left, java.y + top, right - left, bottom - top).intersection(java)
}

/**
 * La fenêtre de Roblox : la seule partie de l'écran que l'app a le droit de regarder.
 * En cas de doute (jeu fermé, réduit, caché par une autre fenêtre, Windows qui ne répond pas) : rien.
 */
class GameWindow {
    @Volatile private var window = 0L
    /** Le jeu a sa fenêtre ouverte, devant ou derrière. */
    val open get() = window != 0L
    private var place: Box? = null
    private var area: ScreenArea? = null

    /** Null si le jeu n'est pas devant. Le même objet tant que la fenêtre ne bouge pas. */
    @Synchronized
    fun area(): ScreenArea? = try { look() } catch (error: Throwable) {
        System.err.println("Fenêtre du jeu introuvable : $error")
        forget()
    }

    private fun forget(): ScreenArea? { window = 0; place = null; area = null; return null }

    private fun look(): ScreenArea? {
        val system = user32 ?: return null
        val front = system.front()
        if (front == 0L) return null
        val owner = system.process(front)
        if (isGame(owner)) window = front
        if (window == 0L || !system.shown(window) || !isGame(system.process(window))) return forget()
        val now = system.inside(window) ?: return forget()
        // Une autre fenêtre est passée devant le jeu : ce qu'elle montre ne nous regarde pas. Les nôtres ne gênent pas.
        if (front != window && owner != ProcessHandle.current().pid() && system.place(front)?.let { touches(it, now) } != false) return null
        if (now != place) { place = now; area = areaOf(now, system.screen(window) ?: return forget()) }
        return area
    }

    private fun isGame(process: Long) = ProcessHandle.of(process).flatMap { it.info().command() }.map(::isRobloxPlayer).orElse(false)

    private fun areaOf(game: Box, screen: Box): ScreenArea? {
        for (device in GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices) {
            val config = device.defaultConfiguration
            val scale = config.defaultTransform.scaleX; val java = config.bounds
            fun same(java: Int, real: Int) = java == real || abs(java * scale - real) <= 2
            if (abs(java.width * scale - screen.width) > 2 || !same(java.x, screen.x) || !same(java.y, screen.y)) continue
            val zone = insideScreen(game, screen, java, scale) ?: return null
            return ScreenArea(Robot(device), zone, scale, Point(screen.x + ((zone.x - java.x) * scale).roundToInt(), screen.y + ((zone.y - java.y) * scale).roundToInt()))
        }
        return null
    }
}

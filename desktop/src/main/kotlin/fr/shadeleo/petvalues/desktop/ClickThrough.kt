package fr.shadeleo.petvalues.desktop

import fr.shadeleo.petvalues.Box
import java.awt.Color
import java.awt.Window
import java.lang.foreign.Arena
import java.lang.foreign.FunctionDescriptor
import java.lang.foreign.Linker
import java.lang.foreign.MemorySegment
import java.lang.foreign.SymbolLookup
import java.lang.foreign.ValueLayout
import javax.swing.JComponent
import javax.swing.JFrame

/** Fenêtre transparente posée sur le jeu. [title] ne s'affiche nulle part : il sert à la retrouver dans Windows. */
fun overlayWindow(title: String, canvas: JComponent) = JFrame(title).apply {
    isUndecorated = true
    type = Window.Type.UTILITY // pas de bouton dans la barre des tâches
    isAlwaysOnTop = true
    focusableWindowState = false
    background = Color(0, 0, 0, 0)
    contentPane = canvas
}

private const val STYLE = -20 // GWL_EXSTYLE
private const val LAYERED = 0x80000L
private const val TRANSPARENT = 0x20L

/** Fonctions de Windows, déjà présentes sur le PC : rien n'est installé. Null si Java ne permet pas de les appeler. */
private class User32 {
    private val linker = Linker.nativeLinker()
    private val library = SymbolLookup.libraryLookup("user32", Arena.global())
    private fun find(name: String, type: FunctionDescriptor) = linker.downcallHandle(library.find(name).get(), type)
    private val findWindow = find("FindWindowW", FunctionDescriptor.of(ValueLayout.JAVA_LONG, ValueLayout.ADDRESS, ValueLayout.ADDRESS))
    private val getStyle = find("GetWindowLongPtrW", FunctionDescriptor.of(ValueLayout.JAVA_LONG, ValueLayout.JAVA_LONG, ValueLayout.JAVA_INT))
    private val setStyle = find("SetWindowLongPtrW", FunctionDescriptor.of(ValueLayout.JAVA_LONG, ValueLayout.JAVA_LONG, ValueLayout.JAVA_INT, ValueLayout.JAVA_LONG))
    private val fromPoint = find("WindowFromPoint", FunctionDescriptor.of(ValueLayout.JAVA_LONG, ValueLayout.JAVA_LONG))

    private val processOf = find("GetWindowThreadProcessId", FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_LONG, ValueLayout.ADDRESS))
    fun process(window: Long): Long = Arena.ofConfined().use { arena ->
        val id = arena.allocate(4, 4)
        processOf.invokeWithArguments(window, id)
        id.get(ValueLayout.JAVA_INT, 0).toLong() and 0xFFFFFFFFL
    }

    fun window(title: String): Long = Arena.ofConfined().use { arena ->
        val bytes = (title + "\u0000").toByteArray(Charsets.UTF_16LE)
        val text = arena.allocate(bytes.size.toLong(), 2)
        MemorySegment.copy(bytes, 0, text, ValueLayout.JAVA_BYTE, 0, bytes.size)
        findWindow.invokeWithArguments(MemorySegment.NULL, text) as Long
    }
    fun style(window: Long) = getStyle.invokeWithArguments(window, STYLE) as Long
    fun style(window: Long, value: Long) { setStyle.invokeWithArguments(window, STYLE, value) }
    private val setFront = find("SetForegroundWindow", FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_LONG))
    private val getFront = find("GetForegroundWindow", FunctionDescriptor.of(ValueLayout.JAVA_LONG))
    fun front(window: Long) { setFront.invokeWithArguments(window) }
    fun front() = getFront.invokeWithArguments() as Long

    fun at(x: Int, y: Int) = fromPoint.invokeWithArguments((y.toLong() shl 32) or (x.toLong() and 0xFFFFFFFFL)) as Long
}

private val user32 by lazy {
    try { User32() } catch (error: Throwable) { System.err.println("Clics à travers les étiquettes impossibles : $error"); null }
}

/** Les clics passent à travers [window] et arrivent dans le jeu. Renvoie faux si ce n'est pas possible. */
fun letClicksThrough(window: JFrame): Boolean = try {
    val system = user32
    val handle = system?.window(window.title) ?: 0L
    if (system == null || handle == 0L) false else {
        val wanted = LAYERED or TRANSPARENT
        system.style(handle, system.style(handle) or wanted)
        system.style(handle) and wanted == wanted
    }
} catch (error: Throwable) {
    System.err.println("Clics à travers les étiquettes impossibles : $error")
    false
}

/** Donne le clavier à [window], que le joueur vient d'ouvrir d'un clic : sans ça, il écrirait encore dans le jeu. */
fun bringToFront(window: JFrame) {
    window.toFront()
    window.requestFocus()
    try { user32?.let { it.front(it.window(window.title)) } } catch (error: Throwable) { System.err.println("Fenêtre restée derrière : $error") }
}

/** Pour les tests : [window] a-t-elle le clavier ? */
internal fun hasKeyboard(window: JFrame): Boolean? = user32?.let { it.front() == it.window(window.title) }

private val games = java.util.concurrent.ConcurrentHashMap<Long, Boolean>()

/**
 * Le milieu de [zone] montre-t-il la fenêtre de Roblox ? Un site comme le calculateur d'Elvebredd ressemble à un
 * trade. En cas de doute (autre écran, fonction indisponible), on fait confiance à l'image.
 */
fun showsRoblox(area: ScreenArea, zone: Box): Boolean {
    if (area.bounds.x != 0 || area.bounds.y != 0) return true
    return try {
        val system = user32 ?: return true
        // Le centre d'un trade est vide, celui du sac est plein : deux points suffisent.
        listOf(zone.centerY, zone.y + zone.height / 4).any { y ->
            val id = system.process(system.at(zone.centerX, y))
            id == ProcessHandle.current().pid() || games.getOrPut(id) {
                ProcessHandle.of(id).flatMap { it.info().command() }.map { it.substringAfterLast('\\').startsWith("Roblox", ignoreCase = true) }.orElse(false)
            }
        }
    } catch (error: Throwable) {
        System.err.println("Fenêtre du jeu introuvable : $error")
        true
    }
}

/** Pour les tests : la fenêtre qui recevrait un clic à cet endroit (vrais pixels) est-elle [window] ? */
internal fun receivesClick(window: JFrame, x: Int, y: Int): Boolean? = user32?.let { it.at(x, y) == it.window(window.title) }

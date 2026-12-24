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
internal class User32 {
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

    private val isShown = find("IsWindowVisible", FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_LONG))
    private val isReduced = find("IsIconic", FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_LONG))
    private val windowPlace = find("GetWindowRect", FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_LONG, ValueLayout.ADDRESS))
    private val insideSize = find("GetClientRect", FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_LONG, ValueLayout.ADDRESS))
    private val toScreen = find("ClientToScreen", FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_LONG, ValueLayout.ADDRESS))
    private val monitorOf = find("MonitorFromWindow", FunctionDescriptor.of(ValueLayout.JAVA_LONG, ValueLayout.JAVA_LONG, ValueLayout.JAVA_INT))
    private val monitorInfo = find("GetMonitorInfoW", FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_LONG, ValueLayout.ADDRESS))
    private fun MemorySegment.rectangle(at: Long = 0): Box {
        fun side(i: Int) = get(ValueLayout.JAVA_INT, at + i * 4)
        return Box(side(0), side(1), side(2) - side(0), side(3) - side(1))
    }

    fun shown(window: Long) = isShown.invokeWithArguments(window) as Int != 0 && isReduced.invokeWithArguments(window) as Int == 0
    /** Place de la fenêtre, puis de son contenu sans le titre ni les bords, puis de son écran : en vrais pixels. */
    fun place(window: Long): Box? = Arena.ofConfined().use { arena ->
        val rect = arena.allocate(16, 4)
        if (windowPlace.invokeWithArguments(window, rect) as Int == 0) null else rect.rectangle()
    }
    fun inside(window: Long): Box? = Arena.ofConfined().use { arena ->
        val rect = arena.allocate(16, 4); val corner = arena.allocate(8, 4)
        if (insideSize.invokeWithArguments(window, rect) as Int == 0 || toScreen.invokeWithArguments(window, corner) as Int == 0) null
        else rect.rectangle().moved(corner.get(ValueLayout.JAVA_INT, 0), corner.get(ValueLayout.JAVA_INT, 4))
    }
    fun screen(window: Long): Box? = Arena.ofConfined().use { arena ->
        val info = arena.allocate(40, 4)
        info.set(ValueLayout.JAVA_INT, 0, 40)
        if (monitorInfo.invokeWithArguments(monitorOf.invokeWithArguments(window, 2) as Long, info) as Int == 0) null else info.rectangle(4)
    }

    fun at(x: Int, y: Int) = fromPoint.invokeWithArguments((y.toLong() shl 32) or (x.toLong() and 0xFFFFFFFFL)) as Long
}

internal val user32 by lazy {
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

/**
 * Le milieu de [zone] montre-t-il la fenêtre de Roblox ? Un site comme le calculateur d'Elvebredd ressemble à un trade,
 * et une autre fenêtre peut être posée sur le jeu. En cas de doute : non.
 */
fun showsRoblox(area: ScreenArea, zone: Box): Boolean = try {
    val system = user32
    // Le centre d'un trade est vide, celui du sac est plein : deux points suffisent.
    system != null && listOf(zone.centerY, zone.y + zone.height / 4).any { y ->
        val id = system.process(system.at(area.corner.x + zone.centerX, area.corner.y + y))
        id == ProcessHandle.current().pid() || ProcessHandle.of(id).flatMap { it.info().command() }.map(::isRobloxPlayer).orElse(false)
    }
} catch (error: Throwable) {
    System.err.println("Fenêtre du jeu introuvable : $error")
    false
}

/** Pour les tests : la fenêtre qui recevrait un clic à cet endroit (vrais pixels) est-elle [window] ? */
internal fun receivesClick(window: JFrame, x: Int, y: Int): Boolean? = user32?.let { it.at(x, y) == it.window(window.title) }

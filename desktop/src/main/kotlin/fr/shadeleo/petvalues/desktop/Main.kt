package fr.shadeleo.petvalues.desktop

import fr.shadeleo.petvalues.*
import java.awt.*
import java.awt.event.ActionListener
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.awt.image.BufferedImage
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.atomic.AtomicReference
import java.util.prefs.Preferences
import javax.swing.JComponent
import javax.swing.JWindow
import javax.swing.SwingUtilities
import javax.swing.Timer
import javax.swing.UIManager
import kotlin.math.abs
import kotlin.system.exitProcess

/** Ramène la fenêtre dans l'écran le plus proche, par exemple si un écran a été débranché. */
fun keepOnScreen(window: Rectangle, screens: List<Rectangle>): Point {
    val screen = screens.minByOrNull { s ->
        val dx = window.centerX - window.centerX.coerceIn(s.minX, s.maxX)
        val dy = window.centerY - window.centerY.coerceIn(s.minY, s.maxY)
        dx * dx + dy * dy
    } ?: return window.location
    return Point(
        window.x.coerceIn(screen.x, maxOf(screen.x, screen.x + screen.width - window.width)),
        window.y.coerceIn(screen.y, maxOf(screen.y, screen.y + screen.height - window.height)),
    )
}

class PopupController(private val prefs: Preferences, private val canHide: Boolean = SystemTray.isSupported()) {
    @Volatile var enabled = prefs.getBoolean("enabled", true); private set
    var expanded = false; private set
    var onQuit: () -> Unit = {}
    var onReload: () -> Unit = {}
    var onEdit: () -> Unit = {}
    var onDownload: () -> Unit = {}
    var onSystem: () -> Unit = {}
    var system = if (prefs.get("system", "SHARK") == "FROST") ValueSystem.FROST else ValueSystem.SHARK; private set
    var banner = prefs.getBoolean("banner", true); private set
    private var state = PopupState(enabled, system, banner)
    val popup = Popup(PopupActions(
        ::toggle, { onReload() }, { onEdit() }, { onDownload() }, ::swapSystem, ::toggleBanner,
        { expand(true) }, { expand(false) }, { leave() },
    ))
    val window = JWindow().apply {
        isAlwaysOnTop = true
        focusableWindowState = false // le jeu garde le clavier
        background = Color(0, 0, 0, 0)
    }
    private val stage = PopupStage(popup)
    /** Place de la bulle à l'écran. Ouvrir le panneau ne la change pas : il se referme toujours au même endroit. */
    private var spot = Point(prefs.getInt("x", 40), prefs.getInt("y", 120))
    val bubblePlace get() = Point(spot)
    private var from = Point()
    private var to = Point()
    /** Ramène doucement la fenêtre dans l'écran. */
    private val glide: Slide = Slide(220, Ease.OUT) {
        val part = glidePart()
        window.setLocation((from.x + (to.x - from.x) * part).toInt(), (from.y + (to.y - from.y) * part).toInt())
    }
    private fun glidePart() = glide.value

    init {
        window.contentPane = stage
        window.pack()
        makeDraggable(popup.bubble)
        makeDraggable(popup.panel)
        popup.update(state)
        settle()
        window.isVisible = !canHide || prefs.getBoolean("visible", true)
        if (window.isVisible) stage.appear()
    }

    private fun screens() = GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices.map { it.defaultConfiguration.bounds }

    /** Bulle fermée : elle reste dans l'écran, et le panneau s'ouvrira du côté où il y a la place. */
    private fun settle() {
        val all = screens()
        spot = keepOnScreen(Rectangle(spot.x, spot.y, BUBBLE, BUBBLE), all)
        val screen = all.firstOrNull { it.contains(spot.x + BUBBLE / 2, spot.y + BUBBLE / 2) } ?: all.first()
        stage.corner(left = spot.x + WIDE > screen.x + screen.width, up = spot.y + TALL > screen.y + screen.height)
        window.setLocation(spot.x - stage.offset.x, spot.y - stage.offset.y)
        stage.repaint()
    }

    /** Ferme l'app, après une petite disparition. */
    fun leave() {
        if (window.isShowing) stage.vanish { onQuit() } else onQuit()
    }

    private fun swapSystem() {
        system = if (system == ValueSystem.SHARK) ValueSystem.FROST else ValueSystem.SHARK
        prefs.put("system", system.name)
        update(state)
        onSystem()
    }

    private fun toggleBanner() {
        banner = !banner
        prefs.putBoolean("banner", banner)
        update(state)
    }

    fun toggle() {
        enabled = !enabled
        prefs.putBoolean("enabled", enabled)
        update(state)
    }

    /** Les réglages viennent toujours d'ici, le reste de [value]. */
    fun update(value: PopupState) {
        val next = value.copy(enabled = enabled, system = system, banner = banner)
        if (next == state) return
        state = next
        popup.update(next)
    }

    fun expand(value: Boolean) {
        if (value == expanded) return
        settle()
        expanded = value
        stage.open(value)
    }

    fun show(value: Boolean) {
        if (!value && !canHide) return
        if (!value) expand(false)
        if (value && !window.isVisible) { settle(); window.isVisible = true; stage.appear() }
        window.isVisible = value
        prefs.putBoolean("visible", value)
    }

    /** Fin d'un déplacement : le panneau ouvert revient entier dans l'écran, la bulle aussi. */
    private fun dropped() {
        val at = window.location
        val inside = if (expanded) keepOnScreen(window.bounds, screens()) else at
        spot = Point(inside.x + stage.offset.x, inside.y + stage.offset.y)
        if (!expanded) {
            spot = keepOnScreen(Rectangle(spot.x, spot.y, BUBBLE, BUBBLE), screens())
            if (spot == Point(at.x + stage.offset.x, at.y + stage.offset.y)) settle()
        }
        val end = Point(spot.x - stage.offset.x, spot.y - stage.offset.y)
        if (end != window.location) {
            from = at; to = end
            glide.go(0.0, false); window.location = at
            glide.go(1.0) { if (!expanded) settle() }
        }
        prefs.putInt("x", spot.x)
        prefs.putInt("y", spot.y)
    }

    private fun makeDraggable(component: JComponent) {
        val mouse = object : MouseAdapter() {
            private var start: Point? = null
            private var origin = Point()
            private var dragging = false

            override fun mousePressed(event: MouseEvent) {
                start = event.locationOnScreen
                origin = window.location
                dragging = false
            }

            override fun mouseDragged(event: MouseEvent) {
                val from = start ?: return
                val dx = event.xOnScreen - from.x
                val dy = event.yOnScreen - from.y
                if (abs(dx) + abs(dy) > 5) dragging = true
                if (dragging) {
                    popup.bubble.model.isArmed = false // un déplacement n'est pas un clic
                    window.setLocation(origin.x + dx, origin.y + dy)
                }
            }

            override fun mouseReleased(event: MouseEvent) {
                if (dragging) dropped()
                start = null
            }
        }
        // En premier, pour désarmer le bouton avant que Swing ne traite le relâchement.
        val existing = component.mouseListeners
        existing.forEach(component::removeMouseListener)
        component.addMouseListener(mouse)
        existing.forEach(component::addMouseListener)
        component.addMouseMotionListener(mouse)
    }
}

/** L'icône de l'app : une patte blanche sur un rond bleu. */
fun appIcon(size: Int): BufferedImage = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB).apply {
    val g = createGraphics().smooth()
    g.scale(size / 64.0, size / 64.0)
    val pen = AwtPen(g)
    pen.block(1.0, 1.0, 62.0, 62.0, 26.0, Skin.Blue)
    pen.icon(fr.shadeleo.petvalues.Icon.PAW, 13.0, 12.5, 38.0, Skin.Blue.lip)
    pen.icon(fr.shadeleo.petvalues.Icon.PAW, 13.0, 10.5, 38.0, Skin.White)
    g.dispose()
}

private fun installTray(controller: PopupController) {
    val image = appIcon(32)
    fun item(text: String, action: () -> Unit) =
        MenuItem(text).apply { addActionListener(ActionListener { SwingUtilities.invokeLater(action) }) }
    val menu = PopupMenu().apply {
        add(item("Afficher / cacher le pop-up") { controller.show(!controller.window.isVisible) })
        add(item("Activer / désactiver les values") { controller.toggle() })
        add(item("Quitter") { controller.leave() })
    }
    val icon = TrayIcon(image, "Values Adopt Me", menu).apply {
        isImageAutoSize = true
        addActionListener { SwingUtilities.invokeLater { controller.show(true) } }
    }
    SystemTray.getSystemTray().add(icon)
}

private fun valuesDate(database: PetDatabase): String {
    val day = Instant.ofEpochMilli(database.fetchedAtMillis).atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("d MMMM", Locale.FRANCE))
    return if (database.isStale(Instant.now())) "$day (anciennes)" else day
}

private fun modified(file: Path) = try { Files.getLastModifiedTime(file) } catch (_: java.io.IOException) { null }

fun main() = SwingUtilities.invokeLater {
    UIManager.put("ToolTipManager.enableToolTipMode", "allWindows") // le pop-up n'a jamais le clavier
    val folder = dataFolder()
    val instance = OnlyOne(folder)
    if (!instance.first) { // déjà ouverte : elle se montre, et celle-ci s'arrête
        instance.callFirst()
        exitProcess(0)
    }
    // Lancée par son icône, l'app n'a pas de console : ses messages vont dans un petit fichier, remis à zéro à chaque fois.
    if (System.getProperty("journal") != null) {
        System.setErr(java.io.PrintStream(java.io.FileOutputStream(folder.resolve("journal.txt").toFile()), true, "UTF-8"))
    }
    val controller = PopupController(Preferences.userRoot().node("fr/shadeleo/petvalues"))
    controller.onQuit = { exitProcess(0) }
    Timer(400) { if (instance.called()) { controller.show(true); controller.expand(true) } }.start()
    val bundled = System.getProperty("paquet")?.let(Path::of) // seulement dans la version du Microsoft Store
    if (bundled != null) try { copyBundled(bundled, folder) } catch (error: java.io.IOException) { System.err.println("Values non copiées : $error") }
    // pet.bd : à côté de l'app si elle est lancée depuis le projet, sinon dans son dossier.
    val file = listOf(Path.of("pet.bd"), folder.resolve("pet.bd")).let { all -> all.firstOrNull(Files::exists) ?: all.last() }
    val downloads = Path.of(System.getProperty("user.home"), "Downloads")
    var refused: Pair<Path, Any?>? = null
    /** Première ouverture sur ce PC : les données téléchargées s'installent d'un seul clic. */
    fun fetchData(): Boolean {
        if (Files.exists(file)) return false
        val found = findData(downloads) ?: return false
        val version = found to modified(found)
        if (version == refused) return false // déjà refusée ou abîmée : on ne redemande pas
        refused = version
        // N'importe quel site peut déposer un fichier de ce nom, et de fausses values feraient rater des trades.
        val yes = javax.swing.JOptionPane.showConfirmDialog(null, "Installer les values de ce fichier ?\n\n${found.fileName}\n\nDis oui seulement si tu l'as téléchargé toi-même.",
            "Values Adopt Me", javax.swing.JOptionPane.YES_NO_OPTION)
        if (yes != javax.swing.JOptionPane.YES_OPTION) return false
        return try { installData(found, folder); true } catch (error: java.io.IOException) {
            System.err.println("Données non installées : $error")
            false
        }
    }
    fetchData()
    // Les pets déjà reconnus, fournis avec l'app : seulement au premier lancement.
    val given = (bundled ?: Path.of("")).resolve("mes-pets.json"); val learned = folder.resolve("mes-pets.json")
    if (Files.exists(given) && !Files.exists(learned)) Files.copy(given, learned)
    val store = DatabaseStore(file)
    var mine = MyPets(folder.resolve("mes-pets.json"))
    val myValues = MyValues(folder.resolve("mes-values.json"))
    var (site, message) = reload(store.load(), null)
    var database = site?.withMine(myValues.values)?.withFrost()
    var catalog: Catalog? = null
    fun buildAppraiser() = Appraiser(database, mine.library(database), controller.system, catalog)
    var appraiser = buildAppraiser()
    val shown = AtomicReference<Pair<ScreenArea, Reading>?>()
    var current: Pair<ScreenArea, Reading>? = null
    val display = TradeDisplay()
    var picker: PetPicker? = null
    var reloading = false
    val clear = Timer(4_000) { message = null }.apply { isRepeats = false }
    var noted: String? = null
    fun refresh() {
        if (message != noted) { noted = message; if (message != null && database != null) clear.restart() }
        val trade = display.last.first.takeIf { controller.enabled && current != null }
        controller.update(PopupState(trade = trade, message = message, date = database?.let(::valuesDate).orEmpty(),
            editing = picker?.active == true, reloading = reloading))
    }
    Timer(120) { refresh() }.start()

    var stamp = modified(file)
    /** Reprend les values du site et les tiennes ; les étiquettes changent sans disparaître. */
    fun apply() {
        database = site?.withMine(myValues.values)?.withFrost()
        appraiser = buildAppraiser()
        refresh()
    }
    fun load() {
        stamp = modified(file)
        val (values, problem) = reload(store.load(), site)
        site = values
        message = problem
        apply()
    }
    fun showPictures() = Thread {
        val images = loadPictures(file.resolveSibling("images-pets"))
        val shapes = images?.let { Catalog(it.values.toList()) }
        SwingUtilities.invokeLater {
            catalog = shapes
            appraiser = buildAppraiser()
            Pictures(images.orEmpty()).let { controller.popup.pictures = it }
        }
    }.apply { isDaemon = true }.start()
    controller.onReload = {
        if (!reloading) {
            reloading = true // le bouton s'allume un instant : on voit que le clic a marché
            refresh()
            message = "Mise à jour…"
            val before = site
            Thread {
                val result = OnlineValues().update(file.toAbsolutePath().parent, before)
                SwingUtilities.invokeLater {
                    reloading = false
                    load() // reprend aussi un pet.bd changé à la main
                    if (result is Refreshed.Updated && result.pictures > 0) showPictures()
                    if (result is Refreshed.Refused) System.err.println("Mise à jour refusée : ${result.reason}")
                    if (result is Refreshed.Offline) System.err.println("Mise à jour impossible : ${result.error}")
                    if (message == null) message = result.said(site?.let(::valuesDate).orEmpty())
                    refresh()
                }
            }.apply { isDaemon = true }.start()
        }
    }
    val excel = ExcelBase(Path.of(System.getProperty("user.home"), "Downloads", "Values Adopt Me.xlsx"), folder.resolve("dernier-excel.xlsx"))
    /** Reprend ce que le joueur a changé dans Excel. */
    fun fromExcel() {
        val base = site ?: return
        try {
            val before = myValues.values
            val next = excel.edits(base, before) ?: return
            myValues.replace(next)
            val count = (next.toSet() - before.toSet()).size.coerceAtLeast((before.toSet() - next.toSet()).size)
            apply()
            message = "✓ $count changement${if (count > 1) "s" else ""} Excel"
        } catch (error: Exception) {
            System.err.println("Excel : $error")
            message = "Excel illisible, rien changé"
        }
        refresh()
    }
    controller.onDownload = {
        fromExcel() // des changements pas encore repris ne doivent pas être écrasés
        val values = database
        message = if (values == null) "Données à télécharger" else try {
            val fresh = excel.write(values)
            try { Desktop.getDesktop().open(excel.file.toFile()) } catch (_: Exception) {
                ProcessBuilder("explorer.exe", "/select,${excel.file}").start() // aucun tableur : on montre le fichier
            }
            if (fresh) "Base ouverte" else "Déjà ouverte"
        } catch (error: Exception) {
            System.err.println("Excel : $error")
            "Excel impossible"
        }
        refresh()
    }
    fromExcel()
    Timer(2_000) { fromExcel() }.start()
    /** Ouvre la petite fenêtre de correction pour cette case. */
    fun edit(slot: SlotValue) {
        val values = database ?: return
        val (area, reading) = current ?: return
        val image = controller.popup.pictures[slot.id] ?: area.capture(reading.area).let { (shot, corner) -> crop(shot, slot.box.moved(-corner.x, -corner.y)) }
        val near = Rectangle((area.bounds.x + slot.box.x / area.scale).toInt(), (area.bounds.y + slot.box.y / area.scale).toInt(), (slot.box.width / area.scale).toInt(), (slot.box.height / area.scale).toInt())
        EditWindow.open(slot, image, values, controller.system, near, onReset = {
            values.forget(slot, mine, myValues)
            apply()
        }) { correction ->
            values.correct(slot, correction, reading.types, mine, myValues)
            apply()
        }
    }
    controller.onEdit = {
        val active = picker?.active == true
        picker?.stop()
        message = when {
            active -> null
            PetPicker({ current }) { slot -> message = null; slot?.let(::edit); refresh() }.also { picker = it }.start() -> "Clique sur un pet"
            else -> "Ouvre ton sac"
        }
        noted = message // reste affiché jusqu'au clic
        clear.stop()
        if (picker?.active != true && message != null) clear.restart()
        refresh()
    }
    controller.onSystem = {
        appraiser = buildAppraiser()
        refresh()
    }
    showPictures()
    if (!Files.exists(file)) Timer(3_000) { // elles peuvent aussi arriver pendant que l'app est ouverte
        if (fetchData()) {
            (it.source as Timer).stop()
            mine = MyPets(folder.resolve("mes-pets.json"))
            load()
            showPictures()
        }
    }.start()
    if (SystemTray.isSupported()) installTray(controller)
    refresh()

    val overlay = LabelOverlay()
    // Un pet en « ? » : l'app essaie de lire son nom sur la fiche, sans rien afficher si elle n'y arrive pas.
    NameReader(shown::get, { database }, { mine.library(database) }, { catalog }, onUnknown = { name, print, types ->
        SwingUtilities.invokeLater {
            // Un vrai objet du jeu, absent du site : il entre dans la base et attend sa value.
            val type = types?.firstOrNull() ?: return@invokeLater
            System.err.println("Ajouté à la base, sans value : « $name » ($type)")
            mine.name(print, myValues.discover(name, type))
            apply()
        }
    }, onCard = { place -> SwingUtilities.invokeLater { overlay.cover(place) } }) { print, pet ->
        SwingUtilities.invokeLater {
            mine.name(print, pet.id)
            appraiser = buildAppraiser()
        }
    }.start()

    // Un pet.bd mis à jour est repris tout seul, sans toucher au bouton.
    Timer(10_000) { if (modified(file).let { it != null && it != stamp }) load() }.start()

    val memory = TradeMemory(); val searching = Searching()
    LiveScanner({ appraiser }, areas = ::allScreens, active = { controller.enabled && robloxIsRunningCached() },
        watching = { memory.waiting }, isGame = ::showsRoblox, memory = SeenMemory(folder.resolve("images-vues.bin")), onUnknown = Unknowns(folder.resolve("inconnus"))::keep) { area, seen ->
        val reading = searching.update(seen, System.nanoTime() / 1_000_000)
        current = if (area != null && reading != null) area to reading else null
        shown.set(current.takeIf { controller.enabled })
        val waiting = memory.update(reading, System.nanoTime() / 1_000_000)
        if (area != null && reading != null && controller.enabled) overlay.show(area, reading, waiting?.room()) else overlay.hide()
        display.update(area, reading.takeIf { controller.enabled }, controller.system, controller.banner, waiting)
        refresh()
    }.start()
}

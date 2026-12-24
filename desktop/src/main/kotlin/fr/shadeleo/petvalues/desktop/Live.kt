package fr.shadeleo.petvalues.desktop

import fr.shadeleo.petvalues.*
import fr.shadeleo.petvalues.Frame
import java.awt.*
import java.awt.geom.AffineTransform
import java.awt.image.BufferedImage
import java.awt.image.DataBufferInt
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference
import javax.swing.JComponent
import javax.swing.JFrame
import javax.swing.SwingUtilities
import javax.swing.Timer
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/** Un écran : [scale] convertit les coordonnées Java en vrais pixels (125 %, 150 %...). */
open class ScreenArea(private val robot: Robot, val bounds: Rectangle, val scale: Double) {
    /** L'écran entier qui contient [bounds]. */
    private val whole = GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices.map { it.defaultConfiguration.bounds }
        .firstOrNull { it.contains(bounds) } ?: bounds
    private val fast = FastScreen.of(Rectangle((whole.x * scale).roundToInt(), (whole.y * scale).roundToInt(), (whole.width * scale).roundToInt(), (whole.height * scale).roundToInt()))

    fun capture(): Frame = capture(bounds)

    /** Capture seulement [region], en vrais pixels. Renvoie l'image et la position de son coin. */
    fun capture(region: Box): Pair<Frame, Point> {
        val wanted = Rectangle(
            bounds.x + floor(region.x / scale).toInt(), bounds.y + floor(region.y / scale).toInt(),
            ceil(region.width / scale).toInt(), ceil(region.height / scale).toInt(),
        ).intersection(bounds)
        return capture(wanted) to Point(((wanted.x - bounds.x) * scale).roundToInt(), ((wanted.y - bounds.y) * scale).roundToInt())
    }

    /** Attend au plus [ms] que l'écran change. Le nombre renvoyé augmente à chaque nouvelle image. */
    open fun waitChange(ms: Int): Long = fast.use { it.refresh(ms); it.frames } ?: run { Thread.sleep(ms.toLong()); -System.nanoTime() }

    protected open fun capture(zone: Rectangle): Frame {
        val real = Rectangle(((zone.x - whole.x) * scale).roundToInt(), ((zone.y - whole.y) * scale).roundToInt(), (zone.width * scale).roundToInt(), (zone.height * scale).roundToInt())
        return fast.use { it.refresh(0); it.read(real) } ?: classic(zone)
    }

    private fun classic(zone: Rectangle): Frame {
        val image = robot.createMultiResolutionScreenCapture(zone).resolutionVariants.maxBy { it.getWidth(null) }
        val width = image.getWidth(null)
        val height = image.getHeight(null)
        val rgb = (image as? BufferedImage)?.takeIf { it.type == BufferedImage.TYPE_INT_RGB }
            ?: BufferedImage(width, height, BufferedImage.TYPE_INT_RGB).apply {
                createGraphics().apply { drawImage(image, 0, 0, null); dispose() }
            }
        return Frame(width, height, (rgb.raster.dataBuffer as DataBufferInt).data)
    }
}

/** La lecture rapide d'un écran, rouverte toute seule après une mise en veille ou un changement de taille. */
private class FastScreen(private val place: Rectangle) {
    private var capture: FastCapture? = null
    private var retryAt = 0L
    private var failures = 0

    /** Null si la lecture rapide n'est pas possible en ce moment. */
    fun <T : Any> use(action: (FastCapture) -> T): T? {
        val open = opened() ?: return null
        return try { action(open).also { failures = 0 } } catch (_: FastCapture.Lost) { lost(open); null }
    }

    @Synchronized
    private fun opened(): FastCapture? {
        capture?.let { return it }
        if (System.nanoTime() < retryAt || failures >= 20) return null
        capture = FastCapture.open(place.x, place.y, place.width, place.height)
        if (capture == null) lost(null)
        return capture
    }

    @Synchronized
    private fun lost(which: FastCapture?) {
        if (which !== capture) return
        capture?.close()
        capture = null
        failures++
        retryAt = System.nanoTime() + minOf(10, failures) * 500_000_000L
    }

    companion object {
        private val screens = java.util.concurrent.ConcurrentHashMap<Rectangle, FastScreen>()
        fun of(place: Rectangle) = screens.getOrPut(place) { FastScreen(place) }
    }
}

fun allScreens(): List<ScreenArea> = GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices.map {
    val config = it.defaultConfiguration
    ScreenArea(Robot(it), config.bounds, config.defaultTransform.scaleX)
}

private var robloxCheckedAt = 0L
private var robloxSeen = false

/** Lister les programmes est lent : on ne le refait que toutes les 3 secondes. */
fun robloxIsRunningCached(): Boolean {
    val now = System.nanoTime()
    if (robloxCheckedAt == 0L || now - robloxCheckedAt > 3_000_000_000) {
        robloxSeen = robloxIsRunning()
        robloxCheckedAt = now
    }
    return robloxSeen
}

fun robloxIsRunning(): Boolean = ProcessHandle.allProcesses().anyMatch { process ->
    process.info().command().map { it.substringAfterLast('\\').startsWith("Roblox", ignoreCase = true) }.orElse(false)
}

/** Étiquettes au-dessus du jeu. Les clics les traversent ; sinon, celle sous la souris s'efface. */
class LabelOverlay {
    /** Une étiquette et ses mouvements : apparition, puis retournement quand sa value change. */
    private class Look(val slot: SlotValue, val born: Long, val before: SlotValue? = null, val changed: Long = 0, val fit: Fit? = null, val fitBefore: Fit? = null, val fitAt: Long = 0)

    private var looks = emptyList<Look>()
    private var labels = emptyList<SlotValue>()
    private var animatedUntil = 0L
    private val motion = Timer(8) { step() }
    /** Fait tourner les roues, seulement s'il y en a. */
    private val wheels: Timer = Timer(TURN) { if (labels.none { it.searching }) stopWheels() else if (!motion.isRunning) paintNow() }
    private fun stopWheels(): Unit = wheels.stop()
    private val fade = Slide(90, Ease.OUT) { paintNow() }
    private var frameBefore: Int? = null
    private var frameAt = 0L

    private fun step() {
        if (System.nanoTime() > animatedUntil) motion.stop()
        paintNow()
    }

    private fun animate(millis: Int) {
        animatedUntil = maxOf(animatedUntil, System.nanoTime() + millis * 1_000_000L)
        if (!motion.isRunning) motion.start()
    }

    private fun part(since: Long, millis: Int, now: Long) = ((now - since) / 1e6 / millis).coerceIn(0.0, 1.0)

    /** Chaque étiquette retrouve la sienne, même déplacée par le défilement ; les nouvelles arrivent en cascade. */
    private fun follow(values: List<SlotValue>, opening: Boolean, reading: Reading): List<Look> {
        val now = System.nanoTime()
        val old = looks.groupBy { it.slot.box.x }
        return values.mapIndexed { i, slot ->
            val fit = if (reading.settling) looks.firstOrNull { it.slot.box == slot.box }?.fit else reading.fit(slot, room)
            val same = old[slot.box.x]?.filter { it.slot.id == slot.id && it.slot.badges == slot.badges || it.slot.box == slot.box }?.minByOrNull { kotlin.math.abs(it.slot.box.y - slot.box.y) }
            if (same == null) {
                val wait = if (opening) minOf(i, 20) * 14 else 0
                animate(wait + POP)
                return@mapIndexed Look(slot, now + wait * 1_000_000L, fit = fit)
            }
            val turned = shortAmount(same.slot.value) != shortAmount(slot.value) || same.slot.searching != slot.searching
            val moved = fit != same.fit
            if (turned) animate(FLIP)
            if (moved) animate(BLEND)
            Look(slot, same.born, if (turned) same.slot else same.before, if (turned) now else same.changed,
                fit, if (moved) same.fit else same.fitBefore, if (moved) now else same.fitAt)
        }
    }

    private companion object { const val POP = 180; const val FLIP = 240; const val BLEND = 180 }
    private var scale = 1.0
    private var clip: Box? = null
    private var hovered: SlotValue? = null

    private val canvas: JComponent = object : JComponent() {
        override fun paintComponent(graphics: Graphics) {
            val g = graphics.create() as Graphics2D
            g.translate(-window.x, -window.y)
            g.translate(origin.x, origin.y)
            g.transform(AffineTransform.getScaleInstance(1 / scale, 1 / scale))
            clip?.let { g.clipRect(it.x, it.y, it.width, it.height) } // rien ne dépasse de la grille
            if (fade.value < 1) g.composite = AlphaComposite.getInstance(AlphaComposite.SRC_OVER, fade.value.toFloat().coerceIn(0f, 1f))
            val now = System.nanoTime()
            val card = card
            looks.filter { it.slot.box != hovered?.box && (card == null || !touches(card, labelZone(it.slot.box))) }.forEach { look ->
                val slot = look.slot
                val zone = labelZone(slot.box)
                val pop = part(look.born, POP, now)
                val flip = if (look.before == null) 1.0 else part(look.changed, FLIP, now)
                look.fit?.let { fit -> drawBorder(g, slot.box, if (look.fitBefore == null) fit.border() else mixed(look.fitBefore.border(), fit.border(), part(look.fitAt, BLEND, now))) }
                if (pop > 0) {
                    val part = g.create() as Graphics2D
                    if (pop < 1 || flip < 1) {
                        part.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
                        val size = Ease.POP.at(pop).coerceAtLeast(0.01)
                        // Le bas reste posé pendant l'apparition ; un changement de value se retourne comme une carte.
                        part.translate(zone.x.toDouble(), zone.bottom.toDouble()); part.scale(size, size); part.translate(-zone.x.toDouble(), -zone.bottom.toDouble())
                        val turn = kotlin.math.abs(kotlin.math.cos(flip * Math.PI)).coerceAtLeast(0.02)
                        part.translate(0.0, zone.centerY.toDouble()); part.scale(1.0, turn); part.translate(0.0, -zone.centerY.toDouble())
                    }
                    val face = if (flip < 0.5) look.before!! else slot
                    if (face.unsure) drawLabel(part, slot.box, null, UNSURE, true)
                    else if (face.value == null) drawMark(part, slot.box, if (face.searching) ((now / 1_000_000 / TURN) % TURNS).toInt() else null)
                    else drawLabel(part, slot.box, face.value, valueTint(face.shark ?: 0.0), slot.narrow)
                    part.dispose()
                }
            }
            frame?.let { (zone, color) -> g.clip = null; drawFrame(g, zone, frameBefore?.let { mixed(it, color, part(frameAt, 220, now)) } ?: color) }
            g.dispose()
        }
    }
    private var origin = Point()
    private var card: Box? = null

    /** La fiche du jeu, sous la souris : aucune étiquette ne se pose dessus. */
    fun cover(place: Box?) {
        if (place == card) return
        card = place
        if (window.isVisible) paintNow()
    }

    private fun touches(a: Box, b: Box) = a.x < b.right && b.x < a.right && a.y < b.bottom && b.y < a.bottom
    private var room: Room? = null
    private var frame: Pair<Box, Int>? = null
    val window: JFrame = overlayWindow("Values Adopt Me - etiquettes", canvas)
    private var through = false
    private val hover = Timer(40) { updateHover() }

    /** [room] : value que tu peux encore ajouter au trade, quand le sac est ouvert pour choisir un pet. */
    fun show(area: ScreenArea, reading: Reading, room: Room? = null) {
        val values = reading.labels
        if (values.isEmpty()) return hide()
        val color = reading.trade?.takeIf { !reading.settling }?.let { frameColor(it.verdict) }
            ?: frame?.second?.takeIf { reading.trade != null }
        val around = color?.let { tradePanel(reading.area) }
        val part = around ?: reading.area
        val zone = Rectangle(
            area.bounds.x + floor(part.x / area.scale).toInt(), area.bounds.y + floor(part.y / area.scale).toInt(),
            ceil(part.width / area.scale).toInt() + 1, ceil(part.height / area.scale).toInt() + 1,
        ).intersection(area.bounds)
        val border = if (around != null) around to color else null
        if (window.isVisible && fade.target == 1.0 && same(values, labels) && window.bounds == zone && room == this.room && border == frame) return
        val opening = !window.isVisible || fade.target == 0.0
        if (opening) { looks = emptyList(); frameBefore = null }
        else if (border?.second != frame?.second) { frameBefore = frame?.second; frameAt = System.nanoTime(); animate(220) }
        this.room = room
        frame = border
        labels = values
        scale = area.scale
        clip = reading.grid?.zone
        origin = area.bounds.location
        looks = follow(values, opening, reading)
        fade.go(1.0, false)
        if (!wheels.isRunning && values.any { it.searching }) wheels.start()
        if (window.bounds != zone) window.bounds = zone
        if (!through) updateHover()
        window.isVisible = true
        if (!through) through = letClicksThrough(window)
        if (!through) hover.start()
        paintNow()
    }

    fun hide() {
        if (!window.isVisible || fade.target == 0.0) return
        hover.stop()
        labels = emptyList()
        // S'efface en douceur, mais vite : le jeu a déjà changé d'écran.
        fade.go(0.0) {
            motion.stop()
            looks = emptyList()
            frame = null
            paintNow() // sinon l'ancienne image réapparaîtrait un instant à la prochaine ouverture
            window.isVisible = false
        }
    }

    private fun same(a: List<SlotValue>, b: List<SlotValue>) =
        a.size == b.size && a.zip(b).all { (x, y) -> x.box == y.box && x.value == y.value && x.shark == y.shark && x.searching == y.searching }

    private fun paintNow() = canvas.paintImmediately(0, 0, canvas.width, canvas.height)

    /** Seule l'étiquette sous la souris s'efface, pas celle du pet qu'on survole. */
    private fun updateHover() {
        val mouse = MouseInfo.getPointerInfo()?.location ?: return
        val x = (mouse.x - origin.x) * scale
        val y = (mouse.y - origin.y) * scale
        val now = labels.firstOrNull {
            val zone = labelZone(it.box)
            x >= zone.x && x < zone.right && y >= zone.y && y < zone.bottom
        }
        if (now?.box != hovered?.box) { hovered = now; canvas.repaint() }
    }
}

/**
 * Regarde l'écran en boucle. Les images restent en mémoire et ne sont jamais enregistrées.
 * Une fois le trade ou l'inventaire trouvé, seule sa zone est relue.
 */
class LiveScanner(
    private val appraiser: () -> Appraiser,
    private val areas: () -> List<ScreenArea>,
    private val active: () -> Boolean,
    private val watching: () -> Boolean = { false },
    /** Vrai si ce point de l'écran (vrais pixels) montre bien le jeu, et pas un site ou une image. */
    private val isGame: (ScreenArea, Box) -> Boolean = { _, _ -> true },
    private val memory: SeenMemory? = null,
    private val onUnknown: (Frame, Set<String>?) -> Unit = { _, _ -> },
    private val onReading: (ScreenArea?, Reading?) -> Unit,
) {
    private class Target(val screen: ScreenArea, var zone: Box)

    /** Suivi rapide d'un sac ouvert. [anchor] : image des catégories, qui ne bougent pas pendant un défilement. */
    private class Bag(val reading: Reading, val grid: Grid, val anchor: IntArray, val reader: GridReader)

    // Plusieurs cases à la fois, sans jamais gêner le jeu.
    private val worker = Executors.newFixedThreadPool((Runtime.getRuntime().availableProcessors() / 3).coerceIn(1, 4)) {
        Thread(it, "lecture-pets").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 }
    }
    private val helper = Executors.newSingleThreadExecutor { Thread(it, "lecture-trade").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 } }
    /** Un lecteur par onglet, gardé d'une ouverture du sac à l'autre : les pets déjà vus s'affichent aussitôt. */
    private val readers = mutableMapOf<Set<String>?, GridReader>()

    private val stabilizer = LabelStabilizer()
    private val pending = AtomicReference<Runnable?>()
    private var bag: Bag? = null
    private var movedAt = 0L
    private var target: Target? = null
    private var last: Reading? = null
    private var lastPixels: IntArray? = null
    private var goodPixels: IntArray? = null
    private var lastAppraiser: Appraiser? = null

    private val thread = Thread({
        while (!Thread.currentThread().isInterrupted) {
            try {
                step()
            } catch (error: Exception) {
                System.err.println("Lecture de l'écran impossible : $error")
                forget()
            }
            try { rest() } catch (_: InterruptedException) { break }
        }
    }, "lecture-ecran").apply { isDaemon = true }

    fun start() = thread.start()
    fun stop() { thread.interrupt(); worker.shutdown(); helper.shutdown() }

    /** Sac ouvert : on attend l'image suivante du jeu, sans rien faire si l'écran ne change pas. */
    private fun rest() {
        val open = bag
        val screen = target?.screen
        when {
            open != null && screen != null -> serial = screen.waitChange(25)
            opening -> Thread.sleep(8)
            else -> Thread.sleep(if (target != null) 40 else 200)
        }
    }

    private var serial = 0L
    /** Le sac vient d'être vu : on attend juste que son animation d'ouverture finisse. */
    private var opening = false

    /** Seul le dernier résultat compte : si l'affichage prend du retard, les anciens sont sautés. */
    private fun publish(area: ScreenArea?, reading: Reading?) {
        val task = Runnable { onReading(area, reading) }
        if (pending.getAndSet(task) == null) SwingUtilities.invokeLater { pending.getAndSet(null)?.run() }
    }

    private var searchedAt = 0L

    private fun step() {
        if (!active()) return forget()
        val open = bag
        if (open != null) {
            if (follow(target!!, open)) return
            bag = null
            // Le trade derrière est plus grand que le sac : relire seulement la place du sac le montrerait coupé.
            target = null
            last = null
            lastPixels = null
        }
        // Pendant un trade, le sac peut s'ouvrir à côté ou par-dessus : on vérifie de temps en temps.
        if (target != null && last?.trade != null && System.nanoTime() - searchedAt > if (alike) 1_000_000_000 else 200_000_000) {
            searchedAt = System.nanoTime()
            find(onlyBag = true)?.let { target = it; stabilizer.reset(); last = null; lastPixels = null; goodPixels = null }
        }
        val goal = target ?: find()?.also { target = it; searchedAt = System.nanoTime(); settledAt = searchedAt } ?: return forget()
        opening = false
        val seen = look(goal)
        if (bag != null || opening) return
        val now = System.nanoTime()
        if (seen != null) readAt = now
        // Lecture ratée mais fenêtre toujours là (fiche ou bulle devant) : les étiquettes restent. Pas trop
        // longtemps, car pendant ce temps l'autre joueur pourrait changer ses pets.
        val shown = stabilizer.update(seen)?.also { held = it }
            ?: held?.takeIf { alike && now - readAt < 3_000_000_000 } ?: return forget()
        // Une case vient d'apparaître : on attend de la confirmer, l'affichage précédent reste en place.
        if (shown.trade != null && shown.settling && now - settledAt < 1_000_000_000) return
        settledAt = now
        publish(goal.screen, shown)
    }

    private var settledAt = 0L

    private fun reader(types: Set<String>?): GridReader =
        readers.getOrPut(types) { GridReader(appraiser(), types, worker, onUnknown).apply { memory?.of(types)?.let(::remember) } }

    /** Le sac est trouvé : les cases sont lues aussitôt, chacune s'affiche dès qu'elle est reconnue. */
    private fun open(goal: Target, frame: Frame, corner: Point, found: GameScreen.Inventory) {
        val grid = found.grid!!
        val before = lastGrid
        val place = grid.moved(corner.x, corner.y)
        lastGrid = place
        opening = true
        if (before == null || before.zone != place.zone || before.columns != place.columns) return // il s'ouvre encore
        opening = false
        val area = found.area.moved(corner.x, corner.y)
        goal.zone = area
        startBag(Reading(emptyList(), null, area, place, found.petsTab, types = found.types), place, sample(frame, grid.tabs))
        lookedBehindAt = 0
        behind = null
        follow(goal, bag!!)
    }

    private fun startBag(reading: Reading, grid: Grid, anchor: IntArray) {
        bag = Bag(reading, grid, anchor, reader(reading.types).apply { seed(emptyList()) })
        quiet = 0
    }

    private var lastGrid: Grid? = null
    private var lastPlaces = emptyList<Box>()
    private var lastSerial = 0L
    private var lastProgress = 0
    /** Nombre de lectures depuis le dernier changement à l'écran. */
    private var quiet = 0

    /** Faux quand le sac n'est plus là. */
    private fun follow(goal: Target, open: Bag): Boolean {
        val now = System.nanoTime()
        val progress = open.reader.progress.get()
        val current = appraiser()
        if (serial != lastSerial || progress != lastProgress || current !== lastAppraiser) quiet = 0
        lastSerial = serial; lastProgress = progress; lastAppraiser = current
        checkBehind(goal.screen, now)
        // Rien n'a bougé depuis plusieurs lectures : il n'y a rien à refaire.
        if (quiet++ > 3 && behind === shownBehind) return true
        open.reader.use(current)
        val (frame, corner) = goal.screen.capture(open.reading.area)
        val grid = open.grid.moved(-corner.x, -corner.y)
        val tabs = sample(frame, grid.tabs)
        val change = changed(open.anchor, tabs)
        if (change > 0.03) when (grid.tab(frame)) {
            Grid.Tab.OPEN -> if (change > 0.8) return false
            Grid.Tab.CHANGED -> {
                // Autre onglet : même grille, autres objets. On continue sans rien rechercher.
                val next = grid.switched(frame)
                if (next == null) {
                    publish(goal.screen, open.reading.copy(labels = emptyList()))
                    return false
                }
                val place = next.moved(corner.x, corner.y)
                startBag(open.reading.copy(labels = emptyList(), grid = place, petsTab = next.petsTab, types = next.types), place, tabs)
                return follow(goal, bag!!)
            }
            Grid.Tab.HIDDEN -> if (change > 0.7) return false // une fiche du jeu peut cacher une partie des onglets
        }
        val labels = open.reader.read(frame, grid).map { it.copy(box = it.box.moved(corner.x, corner.y)) }
        val places = labels.map { it.box }
        if (places != lastPlaces) { movedAt = now; lastPlaces = places }
        shownBehind = behind
        publish(goal.screen, open.reading.copy(behind = behind, labels = labels))
        if (memory != null && now - savedAt > 20_000_000_000 && now - movedAt > 2_000_000_000) {
            savedAt = now
            val seen = readers.mapValues { it.value.remembered() }
            helper.execute { memory.save(seen) }
        }
        return true
    }

    private var savedAt = System.nanoTime()
    private var lookedBehindAt = 0L
    @Volatile private var behind: Reading? = null
    private var shownBehind: Reading? = null
    private val checking = java.util.concurrent.atomic.AtomicBoolean()

    /** Trade encore visible à côté du sac : on suit ce que chacun ajoute, à part, pour ne jamais ralentir les étiquettes. */
    private fun checkBehind(screen: ScreenArea, now: Long) {
        if (now - lookedBehindAt < 700_000_000) return
        lookedBehindAt = now
        if (!watching()) { behind = null; return }
        if (!checking.compareAndSet(false, true)) return
        val from = bag
        helper.execute {
            try {
                val seen = appraiser().readTrade(screen.capture())
                if (bag != null || from == null) behind = seen
            } catch (error: Exception) {
                System.err.println("Lecture du trade impossible : $error")
            } finally { checking.set(false) }
        }
    }

    private fun forget() {
        target = null
        bag = null
        lastGrid = null
        last = null
        lastPixels = null
        goodPixels = null
        held = null
        stabilizer.reset()
        publish(null, null)
    }

    /** Cherche sur tout l'écran, en petit si l'écran est grand. */
    private fun find(onlyBag: Boolean = false): Target? {
        for (area in areas()) {
            val frame = area.capture()
            val factor = if (frame.width > 2000) 2 else 1
            val screen = detectScreen(if (factor == 2) frame.halved() else frame) ?: continue
            if (onlyBag && screen !is GameScreen.Inventory) continue
            val zone = screen.area
            val place = Box(zone.x * factor, zone.y * factor, zone.width * factor, zone.height * factor)
            if (isGame(area, place)) return Target(area, place)
        }
        return null
    }

    private var held: Reading? = null
    private var readAt = 0L
    /** La fenêtre du jeu ressemble encore à la dernière bien lue. */
    private var alike = false

    private fun look(goal: Target): Reading? {
        val zone = goal.zone
        val margin = zone.width / 12
        val (frame, corner) = goal.screen.capture(Box(zone.x - margin, zone.y - margin, zone.width + 2 * margin, zone.height + 2 * margin))
        val pixels = sample(frame, zone.moved(-corner.x, -corner.y))
        val good = goodPixels
        alike = good != null && good.size == pixels.size && changed(good, pixels) < 0.35
        if (good != null && good.size == pixels.size && changed(good, pixels) > 0.6) {
            stabilizer.reset() // la fenêtre du jeu s'est fermée : on enlève tout, sans attendre
            return null
        }
        val current = appraiser()
        if (last != null && current === lastAppraiser && lastPixels?.contentEquals(pixels) == true) return last
        lastPixels = pixels
        lastAppraiser = current
        val screen = detectScreen(frame)
        if (screen is GameScreen.Inventory && screen.grid != null) {
            open(goal, frame, corner, screen)
            last = null
            lastPixels = null
            return null
        }
        if (screen is GameScreen.Trade && cut(goal.screen, frame, corner, screen.area)) {
            target = null // on n'en voit qu'un bout : on recherche sur tout l'écran
            last = null
            return null
        }
        val reading = current.read(frame, screen)?.moved(corner.x, corner.y)
        last = reading
        if (reading != null) goodPixels = pixels
        // Une infobulle peut cacher un bord : on ne réduit jamais la zone regardée.
        val seen = reading?.area
        if (seen != null && (seen.x < zone.x - 4 || seen.y < zone.y - 4 || seen.right > zone.right + 4 || seen.bottom > zone.bottom + 4)) {
            goal.zone = seen
        }
        return reading
    }

    /** Le trade touche le bord de l'image lue, sans que ce soit le bord de l'écran. */
    private fun cut(screen: ScreenArea, frame: Frame, corner: Point, area: Box): Boolean {
        val width = screen.bounds.width * screen.scale; val height = screen.bounds.height * screen.scale
        return area.x <= 1 && corner.x > 2 || area.y <= 1 && corner.y > 2 ||
            area.right >= frame.width - 1 && corner.x + frame.width < width - 3 || area.bottom >= frame.height - 1 && corner.y + frame.height < height - 3
    }

    private fun changed(a: IntArray, b: IntArray): Double {
        var count = 0
        for (i in a.indices) {
            val r = (a[i] shr 16 and 255) - (b[i] shr 16 and 255)
            val g = (a[i] shr 8 and 255) - (b[i] shr 8 and 255)
            val blue = (a[i] and 255) - (b[i] and 255)
            if (maxOf(kotlin.math.abs(r), kotlin.math.abs(g), kotlin.math.abs(blue)) > 24) count++
        }
        return if (a.isEmpty()) 0.0 else count / a.size.toDouble()
    }

    /** Quelques pixels de la zone, pour ne rien recalculer quand elle n'a pas changé. */
    private fun sample(frame: Frame, zone: Box): IntArray {
        val ys = maxOf(0, zone.y) until minOf(frame.height, zone.bottom) step 5
        val xs = maxOf(0, zone.x) until minOf(frame.width, zone.right) step 5
        var i = 0
        val result = IntArray(maxOf(0, ys.count() * xs.count()))
        for (y in ys) for (x in xs) result[i++] = frame.pixels[y * frame.width + x]
        return result
    }
}

package fr.shadeleo.petvalues.android

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.os.Handler
import android.os.HandlerThread
import fr.shadeleo.petvalues.*
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.min

/**
 * Lit l'écran que le joueur a accepté de partager et dit quoi afficher. Rien n'est enregistré ni envoyé.
 * [onReading] reçoit null quand il n'y a plus ni sac ni trade ; les places sont en pixels de l'écran.
 */
class Scanner(
    context: Context, private val projection: MediaProjection, private val screen: () -> Point,
    private val active: () -> Boolean, private val onReading: (Reading?) -> Unit,
) {
    private val density = context.resources.displayMetrics.densityDpi
    private val thread = HandlerThread("lecture").apply { start() }
    private val handler = Handler(thread.looper)
    private val worker = Executors.newSingleThreadExecutor()
    private val stabilizer = LabelStabilizer()
    private var readers = mutableMapOf<Set<String>?, GridReader>()
    @Volatile private var appraiser: Appraiser? = null
    private var size = Point()
    private var scale = 1.0
    private var images: ImageReader? = null
    private var display: VirtualDisplay? = null
    @Volatile private var frame: Frame? = null
    private var grid: Grid? = null
    private var area = Box(0, 0, 0, 0)
    private var lost = 0
    private var progress = -1
    private var searchedAt = 0L
    private var showing = false

    fun use(next: Appraiser) = handler.post {
        appraiser = next
        readers.values.forEach { it.use(next) }
        progress = -1
    }

    fun start() = handler.post { if (follow()) step() }

    fun stop() {
        handler.removeCallbacksAndMessages(null)
        handler.post { display?.release(); images?.close(); worker.shutdown(); thread.quitSafely() }
    }

    /** L'image suit la taille de l'écran. 720 points de haut suffisent pour lire, et ménagent le téléphone. */
    private fun follow(): Boolean {
        val now = screen()
        if (now == size) return true
        size = now
        repairs = 0
        return open(now, 0)
    }

    /**
     * Pendant une rotation, Android garde parfois l'ancien cadrage : l'image arrive décalée, avec de grandes bandes noires, et le reste.
     * Demander une taille à peine différente l'oblige à tout recadrer. Trois essais au plus : un jeu peut avoir de vraies bandes noires.
     */
    private fun repair(now: Frame): Boolean {
        if (repairs >= 3 || now.width > now.height != size.x > size.y || System.nanoTime() - openedAt < 400_000_000 || !shifted(now)) return false
        repairs++
        android.util.Log.i("Values", "Image décalée, recadrage $repairs")
        frame = null
        return open(size, if (repairs % 2 == 1) 2 else 0)
    }

    private fun shifted(now: Frame): Boolean {
        fun black(x: Int, y: Int) = now.pixels[y * now.width + x] and 0xFFFFFF == 0
        val w = now.width; val h = now.height
        fun column(x: Int) = (0 until h step 9).all { black(x, it) }
        fun row(y: Int) = (0 until w step 9).all { black(it, y) }
        return column(w - 1) && column(w * 7 / 8) || column(0) && column(w / 8) || row(0) && row(h / 8) || row(h - 1) && row(h * 7 / 8)
    }
    private var repairs = 0
    private var openedAt = 0L

    private fun open(now: Point, less: Int): Boolean {
        openedAt = System.nanoTime()
        scale = max(1.0, min(now.x, now.y) / 720.0)
        val width = ((now.x / scale).toInt() and 1.inv()) - less; val height = (now.y / scale).toInt() and 1.inv()
        val next = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        val before = images
        images = next
        try {
            display?.apply { resize(width, height, density); surface = next.surface }
                ?: run { display = projection.createVirtualDisplay("lecture", width, height, density, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, next.surface, null, handler) }
        } catch (error: SecurityException) { // le partage vient d'être arrêté
            android.util.Log.w("Values", "Partage arrêté", error)
            return false
        }
        before?.close()
        forget()
        return true
    }

    private val loop = Runnable { if (follow()) step() }

    /** Pendant une correction, le clavier et la fenêtre cachent le jeu : on garde ce qui est affiché. */
    @Volatile var paused = false

    private fun step() {
        val image = images?.acquireLatestImage()
        if (paused) { image?.close(); handler.postDelayed(loop, 100); return }
        // Android n'envoie une image que si l'écran change : sans nouvelle image, on ne relit que si une analyse vient de finir.
        val fresh = image?.use(::copy)
        // L'image décalée peut être la dernière reçue : on la vérifie même si l'écran ne bouge plus.
        if ((fresh ?: frame)?.let(::repair) == true) { handler.postDelayed(loop, 60); return }
        if (fresh != null) { behind(fresh); frame = fresh }
        val seen = frame
        val reader = grid?.let { reader(it.types) }
        when {
            !active() || appraiser == null -> forget()
            seen == null -> {}
            fresh != null || reader != null && reader.progress.get() != progress || grid == null && stabilizing || grid != null && lost > 0 -> read(seen)
        }
        handler.postDelayed(loop, if (!active()) 250 else if (quiet > 15) 150 else if (grid != null) 12 else 60)
    }

    /** Places de nos propres fenêtres à l'écran, à mettre à jour avant de les montrer ou de les déplacer. */
    @Volatile var covers: List<Box> = emptyList()
    private fun Box.small() = Box((x / scale).toInt() - 2, (y / scale).toInt() - 2, (width / scale).toInt() + 5, (height / scale).toInt() + 5)
    private fun touches(a: Box, b: Box) = a.x < b.right && b.x < a.right && a.y < b.bottom && b.y < a.bottom

    /**
     * Notre pop-up cache souvent un bout du sac : on remet ce qu'il y avait derrière, pour que le sac reste reconnu.
     * Seulement autour des cases, là où rien ne bouge : une case cachée n'est jamais inventée.
     */
    private fun behind(now: Frame) {
        val open = grid ?: return
        val before = frame?.takeIf { it.width == now.width && it.height == now.height } ?: return
        val covers = covers.map { it.small() }.filter { touches(it, area) }
        if (covers.isEmpty()) return
        fun around(x: Int, y: Int) = x !in open.zone.x until open.zone.right || y !in open.zone.y until open.zone.bottom
        var seen = 0; var changed = 0
        for (y in max(0, area.y) until min(now.height, area.bottom) step 7) for (x in max(0, area.x) until min(now.width, area.right) step 7) {
            if (!around(x, y) || covers.any { x in it.x until it.right && y in it.y until it.bottom }) continue
            val a = before.pixels[y * now.width + x]; val b = now.pixels[y * now.width + x]
            seen++
            if (kotlin.math.abs((a shr 8 and 0xFF) - (b shr 8 and 0xFF)) > 24 || kotlin.math.abs((a and 0xFF) - (b and 0xFF)) > 24) changed++
        }
        if (seen < 50 || changed * 3 > seen) return // le sac vient de se fermer, ou il est presque tout caché
        for (it in covers) for (y in max(0, it.y) until min(now.height, it.bottom)) for (x in max(0, it.x) until min(now.width, it.right))
            if (around(x, y)) now.pixels[y * now.width + x] = before.pixels[y * now.width + x]
    }

    private var stabilizing = false
    /** Lectures de suite sans aucun changement : on ralentit alors, pour la batterie. */
    private var quiet = 0
    private var last: Reading? = null

    private fun reader(types: Set<String>?) = readers.getOrPut(types) { GridReader(appraiser!!, types, worker) }

    private fun read(seen: Frame) {
        val open = grid
        if (open != null) {
            when (open.tab(seen)) {
                Grid.Tab.OPEN -> { lost = 0; return bag(seen, open) }
                Grid.Tab.CHANGED -> open.switched(seen)?.let { grid = it; lost = 0; return bag(seen, it) }
                Grid.Tab.HIDDEN -> if (++lost < 6) return
            }
            grid = null
        }
        val now = System.nanoTime()
        if (now - searchedAt < 120_000_000) { stabilizing = true; return }
        if (now - searchedAt < 1_500_000_000 && same(seen)) return
        searchedAt = now
        val screen = detectScreen(seen)
        if (screen == null && gone(seen)) return forget()
        if (screen is GameScreen.Inventory && screen.grid != null) {
            grid = screen.grid; area = screen.area; lost = 0
            stabilizer.reset()
            return bag(seen, screen.grid!!)
        }
        val result = stabilizer.update(appraiser!!.read(seen, screen))
        stabilizing = result != null && (result.settling || stabilizer.doubtful) || screen == null && result != null
        if (result == null) forget() else if (!result.settling) publish(result)
        if (screen != null && result?.settling == false) shown = seen to result.area
        read = if (result?.trade != null && !result.settling && !stabilizer.doubtful) seen to result else null
    }

    /** Dernière image dont les étiquettes sont affichées, et sa partie utile. */
    private var shown: Pair<Frame, Box>? = null

    /** L'écran montre autre chose : garder les anciennes étiquettes mettrait une value sur le mauvais pet. */
    private fun gone(now: Frame): Boolean {
        val (before, zone) = shown ?: return false
        if (before.width != now.width || before.height != now.height) return true
        val covers = covers.map { it.small() }
        var seen = 0; var changed = 0
        for (y in max(0, zone.y) until min(now.height, zone.bottom) step 7) for (x in max(0, zone.x) until min(now.width, zone.right) step 7) {
            if (covers.any { x in it.x until it.right && y in it.y until it.bottom }) continue
            val a = before.pixels[y * now.width + x]; val b = now.pixels[y * now.width + x]
            seen++
            if (kotlin.math.abs((a shr 8 and 0xFF) - (b shr 8 and 0xFF)) > 24 || kotlin.math.abs((a and 0xFF) - (b and 0xFF)) > 24) changed++
        }
        return changed * 4 > seen
    }

    /** Dernier trade lu, avec son image. */
    private var read: Pair<Frame, Reading>? = null

    /** Rien n'a bougé dans le trade, à part nos étiquettes : le relire en entier ne servirait qu'à vider la batterie. */
    private fun same(now: Frame): Boolean {
        val (before, reading) = read ?: return false
        if (before.width != now.width || before.height != now.height) return false
        val ours = reading.labels.map { labelZone(it.box) }
        val zone = reading.area
        var changed = 0
        for (y in max(0, zone.y) until min(now.height, zone.bottom) step 6) for (x in max(0, zone.x) until min(now.width, zone.right) step 6) {
            val a = before.pixels[y * now.width + x]; val b = now.pixels[y * now.width + x]
            if (a == b || kotlin.math.abs((a shr 8 and 0xFF) - (b shr 8 and 0xFF)) < 12 && kotlin.math.abs((a and 0xFF) - (b and 0xFF)) < 12) continue
            if (ours.none { x in it.x - 2..it.right + 2 && y in it.y - 2..it.bottom + 2 } && ++changed > 4) return false
        }
        return true
    }

    private fun bag(seen: Frame, open: Grid) {
        val reader = reader(open.types)
        progress = reader.progress.get()
        val covers = covers.map { it.small() }
        publish(Reading(reader.read(seen, open).filter { slot -> covers.none { touches(it, slot.box) } }, null, area, open, open.petsTab, types = open.types))
    }

    private fun publish(reading: Reading) {
        fun Box.real() = Box((x * scale).toInt(), (y * scale).toInt(), (width * scale).toInt(), (height * scale).toInt())
        val next = reading.copy(labels = reading.labels.map { it.copy(box = it.box.real(), print = null) }, area = reading.area.real(), grid = null)
        prints = reading.labels.associate { it.box.real() to it.print }
        if (showing && next == last) { quiet++; return }
        quiet = 0; last = next; showing = true
        onReading(next)
    }

    /** Ce qu'il faut pour apprendre un pet : son empreinte et son image, retrouvées par sa place à l'écran. */
    @Volatile private var prints: Map<Box, Fingerprint?> = emptyMap()
    fun print(box: Box) = prints[box]
    fun picture(box: Box): android.graphics.Bitmap? {
        val seen = frame ?: return null
        val x = (box.x / scale).toInt().coerceIn(0, seen.width - 1); val y = (box.y / scale).toInt().coerceIn(0, seen.height - 1)
        val w = min((box.width / scale).toInt(), seen.width - x); val h = min((box.height / scale).toInt(), seen.height - y)
        return if (w < 1 || h < 1) null else android.graphics.Bitmap.createBitmap(seen.pixels, y * seen.width + x, seen.width, w, h, android.graphics.Bitmap.Config.ARGB_8888)
    }

    private fun forget() {
        grid = null
        stabilizer.reset()
        quiet = 0; last = null; read = null; shown = null
        if (showing) { showing = false; onReading(null) }
    }

    private fun copy(image: Image): Frame {
        val plane = image.planes[0]
        val row = plane.rowStride / 4
        val buffer = plane.buffer.asIntBuffer()
        val pixels = IntArray(image.width * image.height)
        for (y in 0 until image.height) { buffer.position(y * row); buffer.get(pixels, y * image.width, image.width) }
        // Les octets R, V, B, A sont lus d'un coup : selon le sens de lecture, il reste à les remettre dans l'ordre.
        val little = plane.buffer.order() == java.nio.ByteOrder.LITTLE_ENDIAN
        for (i in pixels.indices) {
            val c = pixels[i]
            pixels[i] = if (little) 0xFF000000.toInt() or (c and 0xFF shl 16) or (c and 0xFF00) or (c shr 16 and 0xFF)
            else 0xFF000000.toInt() or (c ushr 8)
        }
        return Frame(image.width, image.height, pixels)
    }
}

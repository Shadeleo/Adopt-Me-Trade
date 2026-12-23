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
    private var frame: Frame? = null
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
        scale = max(1.0, min(now.x, now.y) / 720.0)
        val width = (now.x / scale).toInt() and 1.inv(); val height = (now.y / scale).toInt() and 1.inv()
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

    private fun step() {
        val image = images?.acquireLatestImage()
        // Android n'envoie une image que si l'écran change : sans nouvelle image, on ne relit que si une analyse vient de finir.
        val fresh = image?.use(::copy)
        if (fresh != null) frame = fresh
        val seen = frame
        val reader = grid?.let { reader(it.types) }
        when {
            !active() || appraiser == null -> forget()
            seen == null -> {}
            fresh != null || reader != null && reader.progress.get() != progress || grid == null && stabilizing -> read(seen)
        }
        handler.postDelayed(loop, if (!active()) 250 else if (quiet > 15) 150 else if (grid != null) 12 else 60)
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
        if (screen is GameScreen.Inventory && screen.grid != null) {
            grid = screen.grid; area = screen.area; lost = 0
            stabilizer.reset()
            return bag(seen, screen.grid!!)
        }
        val result = stabilizer.update(appraiser!!.read(seen, screen))
        stabilizing = result != null && result.settling || screen == null && result != null
        if (result == null) forget() else if (!result.settling) publish(result)
        read = if (result?.trade != null && !result.settling) seen to result else null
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
        publish(Reading(reader.read(seen, open), null, area, open, open.petsTab, types = open.types))
    }

    private fun publish(reading: Reading) {
        fun Box.real() = Box((x * scale).toInt(), (y * scale).toInt(), (width * scale).toInt(), (height * scale).toInt())
        val next = reading.copy(labels = reading.labels.map { it.copy(box = it.box.real(), print = null) }, area = reading.area.real(), grid = null)
        if (showing && next == last) { quiet++; return }
        quiet = 0; last = next; showing = true
        onReading(next)
    }

    private fun forget() {
        grid = null
        stabilizer.reset()
        quiet = 0; last = null; read = null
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

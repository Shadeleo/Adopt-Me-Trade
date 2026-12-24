package fr.shadeleo.petvalues.android

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.*
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.os.Build
import android.os.Handler
import android.os.SystemClock
import fr.shadeleo.petvalues.Frame
import kotlin.math.max
import kotlin.math.min

/**
 * Une image du jeu, réduite. Un point (x, y) de l'image est à ([left] + x * [scale], [top] + y * [scale]) sur l'écran.
 * [clean] : nos propres fenêtres n'y sont pas. [at] : quand elle a été demandée.
 */
class Shot(val frame: Frame, val scale: Double, val left: Int, val top: Int, val clean: Boolean, val at: Long)

/** D'où viennent les images du jeu. Tout est appelé sur le fil de lecture. */
interface Eye {
    /** Quelques images par seconde seulement : pendant un défilement, les étiquettes doivent se cacher. */
    val slow: Boolean
    fun start(handler: Handler)
    /** La dernière image pas encore lue. [busy] : un sac ou un trade est ouvert, il faut suivre de près. */
    fun next(busy: Boolean): Shot?
    fun stop()
}

/** 720 points de haut suffisent pour lire, et ménagent le téléphone. */
private const val HIGH = 720.0

/** Le partage d'écran d'Android : fluide, mais il gêne un live. Seul moyen avant Android 11. */
class SharedEye(context: Context, private val projection: MediaProjection, private val screen: () -> Point) : Eye {
    override val slow = false
    private val density = context.resources.displayMetrics.densityDpi
    private var handler: Handler? = null
    private var size = Point()
    private var scale = 1.0
    private var images: ImageReader? = null
    private var display: VirtualDisplay? = null
    private var last: Frame? = null
    private var repairs = 0
    private var openedAt = 0L

    override fun start(handler: Handler) { this.handler = handler }
    override fun stop() { display?.release(); images?.close() }

    override fun next(busy: Boolean): Shot? {
        // L'image suit la taille de l'écran.
        val now = screen()
        if (now != size) { size = now; repairs = 0; if (!open(now, 0)) return null }
        val fresh = images?.acquireLatestImage()?.use(::copy)
        // L'image décalée peut être la dernière reçue : on la vérifie même si l'écran ne bouge plus.
        if ((fresh ?: last)?.let(::repair) == true) return null
        last = fresh ?: return null
        return Shot(fresh, scale, 0, 0, clean = false, at = SystemClock.uptimeMillis())
    }

    private fun open(now: Point, less: Int): Boolean {
        openedAt = System.nanoTime()
        last = null
        scale = max(1.0, min(now.x, now.y) / HIGH)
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
        return true
    }

    /**
     * Pendant une rotation, Android garde parfois l'ancien cadrage : l'image arrive décalée, avec de grandes bandes noires, et le reste.
     * Demander une taille à peine différente l'oblige à tout recadrer. Trois essais au plus : un jeu peut avoir de vraies bandes noires.
     */
    private fun repair(now: Frame): Boolean {
        if (repairs >= 3 || now.width > now.height != size.x > size.y || System.nanoTime() - openedAt < 400_000_000 || !shifted(now)) return false
        repairs++
        android.util.Log.i("Values", "Image décalée, recadrage $repairs")
        return open(size, if (repairs % 2 == 1) 2 else 0)
    }

    private fun shifted(now: Frame): Boolean {
        fun black(x: Int, y: Int) = now.pixels[y * now.width + x] and 0xFFFFFF == 0
        val w = now.width; val h = now.height
        fun column(x: Int) = (0 until h step 9).all { black(x, it) }
        fun row(y: Int) = (0 until w step 9).all { black(it, y) }
        return column(w - 1) && column(w * 7 / 8) || column(0) && column(w / 8) || row(0) && row(h / 8) || row(h - 1) && row(h * 7 / 8)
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

/**
 * Des captures demandées au service d'accessibilité : aucun partage d'écran, donc un live peut tourner en même temps.
 * Android 14 et plus : la fenêtre du jeu seule, sans nos étiquettes. Avant : l'écran entier.
 * Android limite chaque sorte de capture à trois par seconde : les deux sont alternées quand il faut suivre de près.
 */
@android.annotation.TargetApi(34)
class ShotEye(private val service: AccessibilityService, private val game: () -> Game?) : Eye {
    /** La fenêtre du jeu et sa place à l'écran. */
    data class Game(val id: Int, val bounds: Rect)

    private enum class Kind { WINDOW, SCREEN }

    override val slow = true
    private var handler: Handler? = null
    private var ready: Shot? = null
    private var waitingSince = 0L
    private var stopped = false
    private val asked = mutableMapOf(Kind.WINDOW to 0L, Kind.SCREEN to 0L)
    private var lastAsk = 0L
    /** Place du jeu, apprise de la dernière capture de sa fenêtre : les deux sortes d'images sont cadrées pareil. */
    private var place: Rect? = null
    private var alone = Build.VERSION.SDK_INT >= 34
    private var blanks = 0
    private var failures = 0
    private var small: Bitmap? = null
    private val smooth = Paint(Paint.FILTER_BITMAP_FLAG)

    override fun start(handler: Handler) { this.handler = handler }
    override fun stop() { stopped = true; ready = null; small?.recycle(); small = null }

    override fun next(busy: Boolean): Shot? {
        ask(busy)
        return ready.also { ready = null }
    }

    private fun ask(busy: Boolean) {
        val now = SystemClock.uptimeMillis()
        if (stopped || waitingSince != 0L && now - waitingSince < 1_500) return
        val target = game() ?: return
        if (now - lastAsk < if (busy) TWICE else IDLE) return
        fun free(kind: Kind) = now - asked.getValue(kind) >= if (Build.VERSION.SDK_INT == 30) FIRST else LIMIT
        val kind = when {
            alone && blanks == 0 && free(Kind.WINDOW) -> Kind.WINDOW
            (!alone || busy && place != null || blanks > 0) && free(Kind.SCREEN) -> Kind.SCREEN
            alone && free(Kind.WINDOW) -> Kind.WINDOW
            else -> return
        }
        asked[kind] = now; lastAsk = now; waitingSince = now
        val answer = object : AccessibilityService.TakeScreenshotCallback {
            override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
                waitingSince = 0
                result.hardwareBuffer.use { buffer -> if (!stopped) receive(buffer, result.colorSpace, kind, target, now) }
            }
            override fun onFailure(error: Int) {
                waitingSince = 0
                // Trop tôt : Android ne remet pas son compteur à zéro, un court instant suffit.
                if (error == AccessibilityService.ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT) { asked[kind] = SystemClock.uptimeMillis() - LIMIT + 60; return }
                android.util.Log.w("Values", "Capture $kind refusée : $error")
                // Fenêtre invalide : elle vient de changer, la prochaine capture sera bonne.
                if (kind == Kind.WINDOW && error != AccessibilityService.ERROR_TAKE_SCREENSHOT_INVALID_WINDOW && ++failures >= 4) alone = false
            }
        }
        val run = java.util.concurrent.Executor { task -> handler?.post(task) }
        if (kind == Kind.WINDOW && Build.VERSION.SDK_INT >= 34) service.takeScreenshotOfWindow(target.id, run, answer)
        else service.takeScreenshot(android.view.Display.DEFAULT_DISPLAY, run, answer)
    }

    private fun receive(buffer: android.hardware.HardwareBuffer, colors: ColorSpace, kind: Kind, target: Game, at: Long) {
        val hard = Bitmap.wrapHardwareBuffer(buffer, colors) ?: return
        val full = hard.copy(Bitmap.Config.ARGB_8888, false).also { hard.recycle() } ?: return
        val from: Rect; val where: Rect
        if (kind == Kind.WINDOW) {
            // L'image commence au coin de la fenêtre, qui n'est pas toujours le coin de l'écran.
            val same = kotlin.math.abs(full.width - target.bounds.width()) <= 2 && kotlin.math.abs(full.height - target.bounds.height()) <= 2
            where = if (same) Rect(target.bounds.left, target.bounds.top, target.bounds.left + full.width, target.bounds.top + full.height) else Rect(0, 0, full.width, full.height)
            place = where
            from = Rect(0, 0, full.width, full.height)
        } else {
            where = Rect(place?.takeIf { alone } ?: target.bounds)
            if (!where.intersect(0, 0, full.width, full.height)) { full.recycle(); return }
            from = where
        }
        val scale = max(1.0, min(where.width(), where.height()) / HIGH)
        val width = (where.width() / scale).toInt() and 1.inv(); val height = (where.height() / scale).toInt() and 1.inv()
        if (width < 100 || height < 100) { full.recycle(); return }
        val image = small?.takeIf { it.width == width && it.height == height } ?: Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { small?.recycle(); small = it }
        Canvas(image).drawBitmap(full, from, Rect(0, 0, width, height), smooth)
        full.recycle()
        val pixels = IntArray(width * height)
        image.getPixels(pixels, 0, width, 0, 0, width, height)
        // Certains téléphones pourraient rendre la fenêtre du jeu toute unie : l'écran entier prend alors le relais.
        val blank = (pixels.indices step 997).all { pixels[it] == pixels[0] }
        if (kind == Kind.WINDOW) { failures = 0; if (blank) { blanks++; return } else blanks = 0 }
        else if (blanks > 0) { if (!blank && blanks >= 2) { alone = false; blanks = 0; android.util.Log.i("Values", "Fenêtre du jeu illisible seule") } else if (blank) blanks = 0 }
        ready = Shot(Frame(width, height, pixels), scale, where.left, where.top, clean = kind == Kind.WINDOW, at = at)
    }

    private companion object {
        /** Limites d'Android entre deux captures de la même sorte, avec un peu de marge : 1 s sur Android 11, 333 ms ensuite. */
        const val FIRST = 1_020L
        const val LIMIT = 345L
        const val TWICE = 165L
        /** Rien d'ouvert : assez pour voir un trade s'ouvrir, sans vider la batterie. */
        const val IDLE = 400L
    }
}

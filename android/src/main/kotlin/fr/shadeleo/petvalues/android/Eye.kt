package fr.shadeleo.petvalues.android

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.hardware.HardwareBuffer
import android.os.Build
import android.os.Handler
import android.os.SystemClock
import android.util.Log
import android.view.Display
import fr.shadeleo.petvalues.Box
import fr.shadeleo.petvalues.Frame
import fr.shadeleo.petvalues.placeOnScreen
import java.util.concurrent.Executor
import kotlin.math.max
import kotlin.math.min

/**
 * Une image du jeu, réduite. Un point (x, y) de l'image est à ([left] + x * [scale], [top] + y * [scale]) sur l'écran.
 * [clean] : nos propres fenêtres n'y sont pas. [at] : l'instant où elle a été prise, en nanosecondes.
 */
class Shot(val frame: Frame, val scale: Double, val left: Int, val top: Int, val clean: Boolean, val at: Long = System.nanoTime())

/** La fenêtre du jeu et sa place à l'écran. [alone] : rien d'autre que nous n'est posé dessus. */
data class Game(val id: Int, val bounds: Rect, val alone: Boolean)

/** D'où viennent les images du jeu. Tout est appelé sur le fil de lecture. */
interface Eye {
    /** Chaque image du jeu arrive : les étiquettes suivent le défilement. Sinon, elles doivent se cacher pendant qu'il bouge. */
    val fast: Boolean
    /** [ready] est appelé dès qu'une image attend, si l'œil le sait. */
    fun start(handler: Handler, ready: () -> Unit)
    /** La dernière image pas encore lue. [busy] : il faut suivre de près. */
    fun next(busy: Boolean): Shot?
    fun stop()
}

/** 720 points de haut suffisent pour lire, et ménagent le téléphone. */
const val HIGH = 720.0

/**
 * Mode live. Les images du jeu, demandées au service d'accessibilité : aucun partage d'écran, donc un live peut tourner en même temps.
 * Android 14 et plus : la fenêtre du jeu seule, sans rien de ce qui est posé dessus. Avant, ou si le téléphone rend cette
 * fenêtre toute unie : l'écran entier, coupé à la place du jeu, et seulement si aucune autre fenêtre ne le recouvre.
 * [game] regarde ce qui est devant à cet instant. Il est interrogé avant chaque capture, et encore après.
 */
class ShotEye(private val service: AccessibilityService, private val game: () -> Game?) : Eye {
    override val fast = false
    private var handler: Handler? = null
    private var ready: Shot? = null
    @Volatile private var stopped = false
    private var waitingSince = 0L
    private var asked = 0L
    /** Une seule sorte de capture à la fois : les alterner ferait trembler les values si elles ne sont pas cadrées pareil. */
    private var whole = Build.VERSION.SDK_INT < 34
    private var blanks = 0
    private var failures = 0
    private var strange = 0
    private var small: Bitmap? = null
    private val smooth = Paint(Paint.FILTER_BITMAP_FLAG)

    override fun start(handler: Handler, ready: () -> Unit) { this.handler = handler }
    override fun stop() { stopped = true; ready = null; small?.recycle(); small = null }

    override fun next(busy: Boolean): Shot? {
        ask(busy)
        return ready.also { ready = null }
    }

    private fun ask(busy: Boolean) {
        val now = SystemClock.uptimeMillis()
        if (stopped || waitingSince != 0L && now - waitingSince < 1_500) return
        if (now - asked < if (Build.VERSION.SDK_INT == 30) FIRST else if (busy) LIMIT else IDLE) return
        val target = game() ?: return
        if (whole && !target.alone) return
        val full = whole
        asked = now; waitingSince = now
        val answer = object : AccessibilityService.TakeScreenshotCallback {
            override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
                waitingSince = 0
                result.hardwareBuffer.use { buffer ->
                    // Le joueur a pu quitter le jeu entre-temps : l'image est jetée sans être lue.
                    if (!stopped && game() == target) receive(buffer, result.colorSpace, full, target)
                }
            }
            override fun onFailure(error: Int) {
                waitingSince = 0
                if (error == AccessibilityService.ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT) { asked = SystemClock.uptimeMillis() - LIMIT + 60; return }
                Log.w("Values", "Capture refusée : $error")
                // Fenêtre invalide : elle vient de changer, la prochaine capture sera bonne.
                if (!full && error != AccessibilityService.ERROR_TAKE_SCREENSHOT_INVALID_WINDOW && ++failures >= 4) whole = true
            }
        }
        // Arrêté, on répond quand même : l'image doit être rendue à Android.
        val run = Executor { task -> if (stopped || handler?.post(task) != true) task.run() }
        if (!full && Build.VERSION.SDK_INT >= 34) service.takeScreenshotOfWindow(target.id, run, answer)
        else service.takeScreenshot(Display.DEFAULT_DISPLAY, run, answer)
    }

    private fun receive(buffer: HardwareBuffer, colors: android.graphics.ColorSpace, full: Boolean, target: Game) {
        val bounds = target.bounds.run { Box(left, top, width(), height()) }
        val place = placeOnScreen(buffer.width, buffer.height, bounds, full)
        if (place == null) {
            // La fenêtre est en train de changer de taille. Si ça dure, l'écran entier est sans ambiguïté.
            if (!full && ++strange >= 6) { Log.w("Values", "Image ${buffer.width}x${buffer.height} pour $bounds"); whole = true }
            return
        }
        strange = 0
        val hard = Bitmap.wrapHardwareBuffer(buffer, colors) ?: return
        val image = hard.copy(Bitmap.Config.ARGB_8888, false).also { hard.recycle() } ?: return
        val from = place.part.run { Rect(x, y, right, bottom) }
        val where = place.screen
        val scale = max(1.0, min(where.width, where.height) / HIGH)
        val width = (where.width / scale).toInt() and 1.inv(); val height = (where.height / scale).toInt() and 1.inv()
        if (width < 100 || height < 100) { image.recycle(); return }
        val reduced = small?.takeIf { it.width == width && it.height == height } ?: Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { small?.recycle(); small = it }
        Canvas(reduced).drawBitmap(image, from, Rect(0, 0, width, height), smooth)
        image.recycle()
        val pixels = IntArray(width * height)
        reduced.getPixels(pixels, 0, width, 0, 0, width, height)
        if (!full) {
            failures = 0
            // Un écran de chargement peut être uni un moment ; une vraie partie, jamais aussi longtemps.
            if ((pixels.indices step 997).all { pixels[it] == pixels[0] }) { if (++blanks >= 20) whole = true; return }
            blanks = 0
        }
        ready = Shot(Frame(width, height, pixels), scale, where.x, where.y, clean = !full)
    }

    private companion object {
        /** Limites d'Android entre deux captures, avec un peu de marge : 1 s sur Android 11, 333 ms ensuite. */
        const val FIRST = 1_020L
        const val LIMIT = 345L
        /** Rien d'ouvert : assez pour voir un trade s'ouvrir, sans vider la batterie. */
        const val IDLE = 450L
    }
}

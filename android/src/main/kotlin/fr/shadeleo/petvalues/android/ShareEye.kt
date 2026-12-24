package fr.shadeleo.petvalues.android

import android.accessibilityservice.AccessibilityService
import android.graphics.PixelFormat
import android.graphics.Point
import android.media.Image
import android.media.ImageReader
import android.os.Handler
import android.view.WindowManager
import fr.shadeleo.petvalues.Frame
import kotlin.math.max
import kotlin.math.min

/**
 * Mode fluide : chaque image affichée par le téléphone, grâce au partage d'écran d'Android.
 * Seule la place du jeu est lue, et seulement s'il est devant sans rien par-dessus. Sinon, plus aucune image n'est reçue.
 */
class ShareEye(private val service: AccessibilityService, private val share: Share, private val game: () -> Game?) : Eye {
    override val fast = true
    private val density = service.resources.displayMetrics.densityDpi
    private val windows = service.getSystemService(WindowManager::class.java)
    private var handler: Handler? = null
    private var ready: () -> Unit = {}
    private var images: ImageReader? = null
    private var size = Point()
    private var scale = 1.0
    private var open = false
    private var openedAt = 0L
    private var repairs = 0
    private var last: Frame? = null
    /** Pendant qu'un sac est ouvert, les images tournent dans les mêmes tableaux : la mémoire ne se remplit pas à chaque image. */
    private val spare = ArrayDeque<IntArray>()

    override fun start(handler: Handler, ready: () -> Unit) { this.handler = handler; this.ready = ready }
    override fun stop() { hide(); images?.close(); images = null; spare.clear(); last = null }

    private fun hide() {
        if (open) share.hide()
        open = false; last = null
        images?.acquireLatestImage()?.close()
    }

    override fun next(busy: Boolean): Shot? {
        val target = game()
        if (target == null || !target.alone) { hide(); return null }
        val now = windows.maximumWindowMetrics.bounds.let { Point(it.width(), it.height()) }
        if (!open || now != size) { if (now != size) { size = now; repairs = 0 }; if (!show(0)) return null }
        val image = images?.acquireLatestImage()
        val at = image?.timestamp ?: 0
        val fresh = image?.use { copy(it, target, busy) }
        // L'image décalée peut être la dernière reçue : on la vérifie même si l'écran ne bouge plus.
        if ((fresh ?: last)?.let(::repair) == true) return null
        last = fresh ?: return null
        val clock = System.nanoTime()
        return Shot(fresh, scale, left, top, clean = false, at = if (at in clock - 500_000_000..clock) at else clock)
    }

    private fun show(less: Int): Boolean {
        openedAt = System.nanoTime(); last = null
        scale = max(1.0, min(size.x, size.y) / HIGH)
        val width = ((size.x / scale).toInt() and 1.inv()) - less; val height = (size.y / scale).toInt() and 1.inv()
        val before = images
        if (before == null || before.width != width || before.height != height) {
            images = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 3).apply { setOnImageAvailableListener({ ready() }, handler) }
            spare.clear()
        }
        open = share.show(images!!.surface, width, height, density)
        if (before !== images) before?.close()
        return open
    }

    /**
     * Pendant une rotation, Android garde parfois l'ancien cadrage : l'image arrive décalée, avec de grandes bandes noires, et le reste.
     * Demander une taille à peine différente l'oblige à tout recadrer. Trois essais au plus : un jeu peut avoir de vraies bandes noires.
     */
    private fun repair(now: Frame): Boolean {
        if (repairs >= 3 || System.nanoTime() - openedAt < 400_000_000 || !shifted(now)) return false
        repairs++
        show(if (repairs % 2 == 1) 2 else 0)
        return true
    }

    private fun shifted(now: Frame): Boolean {
        fun black(x: Int, y: Int) = now.pixels[y * now.width + x] and 0xFFFFFF == 0
        val w = now.width; val h = now.height
        fun column(x: Int) = (0 until h step 9).all { black(x, it) }
        fun row(y: Int) = (0 until w step 9).all { black(it, y) }
        return column(w - 1) && column(w * 7 / 8) || column(0) && column(w / 8) || row(0) && row(h / 8) || row(h - 1) && row(h * 7 / 8)
    }

    private var left = 0
    private var top = 0

    private fun copy(image: Image, target: Game, reuse: Boolean): Frame? {
        val x = (target.bounds.left / scale).toInt().coerceIn(0, image.width); val y = (target.bounds.top / scale).toInt().coerceIn(0, image.height)
        val width = (target.bounds.right / scale).toInt().coerceIn(x, image.width) - x; val height = (target.bounds.bottom / scale).toInt().coerceIn(y, image.height) - y
        if (width < 100 || height < 100) return null
        left = (x * scale).toInt(); top = (y * scale).toInt()
        val pixels = if (reuse) {
            if (spare.firstOrNull()?.size != width * height) spare.clear()
            (if (spare.size < 5) IntArray(width * height) else spare.removeFirst()).also(spare::addLast)
        } else IntArray(width * height)
        val plane = image.planes[0]
        val row = plane.rowStride / 4
        val buffer = plane.buffer.order(java.nio.ByteOrder.LITTLE_ENDIAN).asIntBuffer()
        for (line in 0 until height) { buffer.position((y + line) * row + x); buffer.get(pixels, line * width, width) }
        // Les octets arrivent dans l'ordre rouge, vert, bleu : il reste à échanger rouge et bleu.
        for (i in pixels.indices) { val c = pixels[i]; pixels[i] = 0xFF000000.toInt() or (c and 0xFF shl 16) or (c and 0xFF00) or (c shr 16 and 0xFF) }
        return Frame(width, height, pixels)
    }
}

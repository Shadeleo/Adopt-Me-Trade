package fr.shadeleo.petvalues.desktop

import java.awt.AlphaComposite
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import javax.swing.JComponent
import javax.swing.JPanel
import javax.swing.Timer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow

/** Façons d'avancer : [SMOOTH] part et s'arrête doucement, [OUT] part vite, [POP] dépasse un peu puis se pose. */
enum class Ease(private val curve: (Double) -> Double) {
    SMOOTH({ (1 - cos(it * PI)) / 2 }), OUT({ 1 - (1 - it).pow(3) }), POP({ 1 + 2.4 * (it - 1).pow(3) + 1.4 * (it - 1).pow(2) });
    fun at(part: Double) = curve(part.coerceIn(0.0, 1.0))
}

/** Une valeur qui glisse jusqu'à sa cible. Si la cible change en route, elle repart d'où elle est. */
internal class Slide(private val millis: Int, private val ease: Ease = Ease.SMOOTH, start: Double = 0.0, private val step: () -> Unit) {
    var value = start; private set
    var target = start; private set
    private var from = start
    private var begin = 0L
    private var done: () -> Unit = {}
    private val timer = Timer(8) { tick() }.apply { isCoalesce = true }
    val moving get() = timer.isRunning

    /** [then] n'est appelé que si le mouvement va au bout. */
    fun go(next: Double, animate: Boolean = true, then: () -> Unit = {}) {
        if (next == target && moving && animate) { done = then; return }
        if (next == target && value == next) return then()
        from = value; target = next; begin = System.nanoTime(); done = then
        if (animate) timer.start() else { timer.stop(); value = next; step(); done() }
    }

    private fun tick() {
        val part = (System.nanoTime() - begin) / 1e6 / millis
        value = if (part >= 1) target else from + (target - from) * ease.at(part)
        if (part >= 1) timer.stop()
        step()
        if (part >= 1) done()
    }
}

/** Une image nette du composant, pour l'agrandir ou l'effacer sans le redessiner à chaque étape. */
internal fun JComponent.picture(scale: Double): BufferedImage {
    val image = BufferedImage(maxOf(1, (width * scale).toInt()), maxOf(1, (height * scale).toInt()), BufferedImage.TYPE_INT_ARGB_PRE)
    image.createGraphics().apply { scale(scale, scale); paint(this); dispose() }
    return image
}

/** Dessine [image] agrandie de [zoom] autour du point ([x], [y]), avec l'opacité [alpha]. */
internal fun Graphics2D.popped(image: BufferedImage, left: Int, top: Int, width: Int, height: Int, x: Double, y: Double, zoom: Double, alpha: Double) {
    if (alpha <= 0 || zoom <= 0) return
    val g = create() as Graphics2D
    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
    g.composite = AlphaComposite.getInstance(AlphaComposite.SRC_OVER, alpha.coerceIn(0.0, 1.0).toFloat())
    g.translate(x, y); g.scale(zoom, zoom); g.translate(-x, -y)
    g.drawImage(image, left, top, width, height, null)
    g.dispose()
}

/** Fait apparaître [child] en grandissant depuis un point, et disparaître de la même façon. */
internal class PopStage(private val child: JComponent, private val x: Double, private val y: Double) : JPanel(null) {
    private var image: BufferedImage? = null
    private val slide = Slide(190, Ease.POP) { repaint() }

    init {
        isOpaque = false
        preferredSize = child.preferredSize
        child.setSize(child.preferredSize)
        child.doLayout()
        child.isVisible = false
        add(child)
    }

    private fun snap() { image = child.picture(graphicsConfiguration?.defaultTransform?.scaleX ?: 2.0) }

    fun open(then: () -> Unit) { snap(); slide.go(1.0) { child.isVisible = true; image = null; repaint(); then() } }
    fun close(then: () -> Unit) { snap(); child.isVisible = false; slide.go(0.0, then = then) }

    override fun paintComponent(graphics: Graphics) {
        val g = graphics.smooth()
        image?.let { g.popped(it, 0, 0, child.width, child.height, x, y, 0.6 + 0.4 * slide.value, slide.value * 1.3) }
        g.dispose()
    }
}

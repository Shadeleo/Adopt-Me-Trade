package fr.shadeleo.petvalues.desktop

import fr.shadeleo.petvalues.*
import java.awt.*
import java.awt.geom.AffineTransform
import java.awt.geom.Arc2D
import java.awt.geom.Path2D
import java.awt.geom.RoundRectangle2D
import javax.swing.JButton

internal fun argb(color: Int) = Color(color, true)

/** Couleurs du design partagé, pour les champs de texte de Swing. */
internal object Toy {
    val Frame = argb(Skin.Frame)
    val Ink = argb(Skin.Ink)
    val Red = argb(Skin.Red.face)
}

private val round = AwtPen::class.java.getResourceAsStream(Skin.FONT)!!.use { Font.createFont(Font.TRUETYPE_FONT, it) }
internal fun toyFont(size: Float): Font = round.deriveFont(size)

internal fun mix(a: Color, b: Color, part: Double) = argb(mixed(a.rgb, b.rgb, part))

/** Le design partagé, dessiné avec Java2D. */
internal class AwtPen(private var g: Graphics2D) : Pen {
    private class Shape : Outline {
        val path = Path2D.Double()
        override fun move(x: Double, y: Double) = path.moveTo(x, y)
        override fun line(x: Double, y: Double) = path.lineTo(x, y)
        override fun quad(x1: Double, y1: Double, x: Double, y: Double) = path.quadTo(x1, y1, x, y)
        override fun curve(x1: Double, y1: Double, x2: Double, y2: Double, x: Double, y: Double) = path.curveTo(x1, y1, x2, y2, x, y)
        override fun close() = path.closePath()
        override fun box(x: Double, y: Double, w: Double, h: Double, arc: Double) = path.append(RoundRectangle2D.Double(x, y, w, h, arc, arc), false)
        override fun arc(x: Double, y: Double, w: Double, h: Double, from: Double, extent: Double) = path.append(Arc2D.Double(x, y, w, h, from, extent, Arc2D.OPEN), false)
    }

    private fun shape(make: Outline.() -> Unit) = Shape().apply(make).path

    override fun keep(draw: () -> Unit) {
        val before = g
        g = before.create() as Graphics2D
        try { draw() } finally { g.dispose(); g = before }
    }
    override fun move(x: Double, y: Double) = g.translate(x, y)
    override fun scale(x: Double, y: Double) = g.scale(x, y)
    override fun turn(degrees: Double, x: Double, y: Double) = g.rotate(Math.toRadians(degrees), x, y)
    override fun clip(make: Outline.() -> Unit) = g.clip(shape(make))
    override fun fade(alpha: Double) {
        val now = (g.composite as? AlphaComposite)?.alpha ?: 1f
        g.composite = AlphaComposite.getInstance(AlphaComposite.SRC_OVER, now * alpha.toFloat().coerceIn(0f, 1f))
    }
    override fun fill(color: Int, make: Outline.() -> Unit) { g.color = argb(color); g.fill(shape(make)) }
    override fun fill(top: Int, bottom: Int, from: Double, to: Double, make: Outline.() -> Unit) {
        g.paint = GradientPaint(0f, from.toFloat(), argb(top), 0f, to.toFloat(), argb(bottom))
        g.fill(shape(make))
    }
    override fun stroke(color: Int, width: Double, make: Outline.() -> Unit) {
        g.color = argb(color)
        g.stroke = BasicStroke(width.toFloat(), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        g.draw(shape(make))
    }

    /** Le petit espace des milliers manque dans certaines polices. */
    private fun outline(text: String, size: Double) = toyFont(size.toFloat()).createGlyphVector(g.fontRenderContext, text.replace('\u202F', '\u00A0'))
    override fun measure(text: String, size: Double) = outline(text, size).logicalBounds.width
    override fun text(text: String, x: Double, y: Double, size: Double, color: Int, edge: Int?, line: Double, wide: Double, tall: Double) {
        val shape = AffineTransform(wide, 0.0, 0.0, tall, x, y).createTransformedShape(outline(text, size).outline)
        if (edge != null) {
            g.color = argb(edge)
            g.stroke = BasicStroke(line.toFloat(), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
            g.draw(shape)
        }
        g.color = argb(color)
        g.fill(shape)
    }
}

/** Dessine avec le design partagé, puis remet [this] comme avant. */
internal inline fun Graphics.pen(draw: Pen.() -> Unit) { val g = smooth(); try { AwtPen(g).draw() } finally { g.dispose() } }

/** Un seul bouton : la pastille glisse du requin (Shark) au flocon (Frost). */
class SystemSwitch(action: () -> Unit) : JButton() {
    private val slide = Slide(280, Ease.SMOOTH) { repaint() }
    val moving get() = slide.moving
    var frost = false
        set(value) {
            field = value
            slide.go(if (value) 1.0 else 0.0, isShowing)
            toolTipText = if (value) "Values en Frost" else "Values en Shark"
            getAccessibleContext().accessibleName = "Passer de Shark à Frost"
        }

    init {
        plain(action)
        frost = false
    }

    override fun paintComponent(graphics: Graphics) =
        graphics.pen { systemSwitch(width.toDouble(), height.toDouble(), slide.value, if (model.isRollover) 1.0 else 0.0) }
}

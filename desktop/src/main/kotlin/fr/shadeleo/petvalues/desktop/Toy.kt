package fr.shadeleo.petvalues.desktop

import java.awt.*
import java.awt.font.TextLayout
import java.awt.geom.AffineTransform
import java.awt.geom.Ellipse2D
import java.awt.geom.RoundRectangle2D
import javax.swing.JButton
import kotlin.math.PI

/** Une couleur de bouton et celle de sa tranche, plus foncée, en dessous. */
internal class Paint3D(val face: Color, val lip: Color)

/** Couleurs du jeu : panneaux bleu ciel, cadres bleus, gros boutons brillants. */
internal object Toy {
    val Sky = Color(0xC4F1FF)
    val Frame = Color(0x2AA9E0)
    val Deep = Color(0x1C74A6)
    val Ink = Color(0x2F3440)
    val Soft = Color(0x7C8A99)
    val Green = Paint3D(Color(0x4FCB5A), Color(0x2B9A40))
    val Red = Paint3D(Color(0xEE4057), Color(0xAE2238))
    val Orange = Paint3D(Color(0xFF9D2B), Color(0xD36C10))
    val Yellow = Paint3D(Color(0xFFCB3D), Color(0xCF9112))
    val Blue = Paint3D(Color(0x3DB8F0), Color(0x1C82B8))
    val Grey = Paint3D(Color(0xB9C4CE), Color(0x8794A1))
}

private val round = listOf("Arial Rounded MT Bold", "Segoe UI Black", "Segoe UI")
    .first { it == "Segoe UI" || it in GraphicsEnvironment.getLocalGraphicsEnvironment().availableFontFamilyNames }
internal fun toyFont(size: Float): Font = Font(round, if (round == "Segoe UI") Font.BOLD else Font.PLAIN, 1).deriveFont(size)

internal fun mix(a: Color, b: Color, part: Double) = Color(
    (a.red + (b.red - a.red) * part).toInt(), (a.green + (b.green - a.green) * part).toInt(), (a.blue + (b.blue - a.blue) * part).toInt())

internal fun Graphics2D.round(x: Double, y: Double, w: Double, h: Double, arc: Double, color: Color) {
    this.color = color
    fill(RoundRectangle2D.Double(x, y, w, h, arc, arc))
}

/** Bouton en relief : une tranche foncée dessous, un reflet en haut. [down] : enfoncé. */
internal fun Graphics2D.block(x: Double, y: Double, w: Double, h: Double, arc: Double, paint: Paint3D, down: Double = 0.0, light: Double = 0.0) {
    val lip = (h * 0.11).coerceIn(3.0, 6.0)
    val drop = lip * 0.75 * down
    round(x, y + lip, w, h - lip, arc, paint.lip)
    val face = mix(paint.face, Color.WHITE, 0.2 * light)
    this.paint = GradientPaint(0f, (y + drop).toFloat(), mix(face, Color.WHITE, 0.12), 0f, (y + h - lip).toFloat(), mix(face, paint.lip, 0.18))
    fill(RoundRectangle2D.Double(x, y + drop, w, h - lip, arc, arc))
    val shine = (h - lip) * 0.42
    val g = create() as Graphics2D
    g.clip(RoundRectangle2D.Double(x, y + drop, w, h - lip, arc, arc))
    g.color = Color(255, 255, 255, 60)
    g.fill(RoundRectangle2D.Double(x + 3, y + drop + 2.5, w - 6, shine, arc * 0.7, arc * 0.7))
    g.dispose()
}

/** Case blanche cerclée de bleu, comme celles du sac. */
internal fun Graphics2D.cell(x: Double, y: Double, w: Double, h: Double, arc: Double, fill: Color = Color.WHITE, edge: Color = Toy.Frame, line: Double = 3.0) {
    round(x, y, w, h, arc, edge)
    round(x + line, y + line, w - 2 * line, h - 2 * line, arc - line * 1.6, fill)
}

/** Plaque penchée à rayures, derrière les fenêtres du jeu. */
internal fun Graphics2D.slab(x: Double, y: Double, w: Double, h: Double, degrees: Double) {
    val g = create() as Graphics2D
    g.rotate(Math.toRadians(degrees), x + w / 2, y + h / 2)
    val plate = RoundRectangle2D.Double(x, y, w, h, 26.0, 26.0)
    g.color = Toy.Deep
    g.fill(plate)
    g.clip(plate)
    g.color = Color(0x17638F)
    g.stroke = BasicStroke(9f)
    var at = x - h
    while (at < x + w) { g.draw(java.awt.geom.Line2D.Double(at, y + h, at + h * 0.6, y)); at += 24 }
    g.dispose()
}

/** Texte épais cerné de foncé, comme les titres du jeu. [side] : 0 à gauche, 1 au centre, 2 à droite. Renvoie sa largeur. */
internal fun Graphics2D.sticker(value: String, x: Double, y: Double, size: Float, fill: Color, edge: Color?, side: Int, room: Double): Double {
    if (value.isEmpty()) return 0.0
    var layout = TextLayout(value, toyFont(size), fontRenderContext)
    val scale = minOf(1.0, room / layout.advance)
    if (scale < 1) layout = TextLayout(value, toyFont((size * scale).toFloat()), fontRenderContext)
    val wide = layout.advance.toDouble()
    val shape = layout.getOutline(AffineTransform.getTranslateInstance(x - wide * side / 2, y))
    if (edge != null) {
        color = edge
        stroke = BasicStroke((size * scale * 0.2).toFloat(), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        draw(shape)
    }
    color = fill
    fill(shape)
    return wide
}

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

    override fun paintComponent(graphics: Graphics) {
        val g = graphics.smooth()
        val at = slide.value
        val w = width.toDouble(); val h = height.toDouble()
        g.block(0.0, 0.0, w, h, h, Paint3D(mix(Color(0x2C7FD0), Color(0x86DDF8), at), mix(Color(0x1C5794), Color(0x3BA3CC), at)), light = if (model.isRollover) 1.0 else 0.0)
        val inner = h - 5
        val icon = inner * 0.56
        Icon.SHARK.paint(g, inner / 2 - icon / 2, inner / 2 - icon / 2, icon, Color(255, 255, 255, 190))
        Icon.FROST.paint(g, w - inner / 2 - icon / 2, inner / 2 - icon / 2, icon, Color(255, 255, 255, 220))
        val knob = inner - 6
        val x = 3 + (w - inner) * at
        g.color = Color(0, 0, 0, 45)
        g.fill(Ellipse2D.Double(x, 5.0, knob, knob))
        g.color = Color.WHITE
        g.fill(Ellipse2D.Double(x, 3.0, knob, knob))
        // L'icône tourne pendant le passage, et change à mi-chemin.
        g.rotate(at * 2 * PI, x + knob / 2, 3 + knob / 2)
        val size = knob * 0.66
        (if (at < 0.5) Icon.SHARK else Icon.FROST).paint(g, x + (knob - size) / 2, 3 + (knob - size) / 2, size, if (at < 0.5) Color(0x2C7FD0) else Color(0x2BA6D6))
        g.dispose()
    }
}

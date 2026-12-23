package fr.shadeleo.petvalues.desktop

import fr.shadeleo.petvalues.Box
import fr.shadeleo.petvalues.CLOSE_COLOR
import fr.shadeleo.petvalues.EPIC
import fr.shadeleo.petvalues.LABEL_EDGE
import fr.shadeleo.petvalues.LEGENDARY
import fr.shadeleo.petvalues.FITS_COLOR
import fr.shadeleo.petvalues.Fit
import fr.shadeleo.petvalues.TOO_MUCH_COLOR
import fr.shadeleo.petvalues.Verdict
import fr.shadeleo.petvalues.shortAmount
import fr.shadeleo.petvalues.labelZone
import fr.shadeleo.petvalues.valueLevel
import java.awt.BasicStroke
import java.awt.Color
import java.awt.GradientPaint
import java.awt.Graphics2D
import java.awt.font.TextLayout
import java.awt.geom.AffineTransform
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage

internal val Unknown = Color(0xB4BCCB)
/** Comme les raretés du jeu : jaune légendaire dès 10 Shark, violet épique dès 5, et du rouge foncé (0) au vert foncé (5) en dessous. */
fun valueColor(shark: Double): Color {
    if (shark >= LEGENDARY) return Color(0xFFC21A)
    if (shark >= EPIC) return Color(0x9B3DF0)
    val steps = listOf(Color(0xB3261E), Color(0xC9501A), Color(0xB98A00), Color(0x5F9A1E), Color(0x15803D))
    val place = valueLevel(shark) * (steps.size - 1)
    val i = place.toInt().coerceAtMost(steps.size - 2)
    return mix(steps[i], steps[i + 1], place - i)
}

/** Contour du trade : vert si tu ne perds rien, rouge si tu perds, jaune tant qu'un objet est inconnu. */
fun frameColor(verdict: Verdict): Color = when (verdict) {
    Verdict.WIN, Verdict.FAIR -> Color(0x22C55E)
    Verdict.LOSE -> Color(0xEF4444)
    Verdict.INCOMPLETE -> Color(0xFFCB3D)
}

/** Le panneau entier du trade, calculé depuis ses deux grilles. */
fun tradePanel(grids: Box): Box {
    val side = grids.width * 34 / 1000
    val top = grids.width * 66 / 1000
    return Box(grids.x - side, grids.y - top, grids.width + 2 * side, grids.height + top + grids.width * 12 / 100)
}

fun drawFrame(graphics: Graphics2D, panel: Box, color: Color) {
    val g = graphics.smooth()
    val line = panel.width * 0.009f
    g.color = color
    g.stroke = BasicStroke(line)
    g.draw(RoundRectangle2D.Double(panel.x + line / 2.0, panel.y + line / 2.0, panel.width - line * 1.0, panel.height - line * 1.0, line * 4.0, line * 4.0))
    g.dispose()
}

/** Pendant un trade : bordure verte si tu peux ajouter ce pet sans perdre, jaune si tu perds un peu, rouge sinon. */
fun drawBorder(graphics: Graphics2D, slot: Box, fit: Fit) = drawBorder(graphics, slot, fit.border())

internal fun Fit.border() = Color(when (this) { Fit.GOOD -> FITS_COLOR; Fit.CLOSE -> CLOSE_COLOR; Fit.BAD -> TOO_MUCH_COLOR })

fun drawBorder(graphics: Graphics2D, slot: Box, color: Color) {
    val g = graphics.smooth()
    val line = (slot.width / 25 / 2 * 2).coerceAtLeast(2)
    g.color = color
    g.stroke = BasicStroke(line.toFloat())
    val arc = slot.width * 0.12
    g.draw(RoundRectangle2D.Double(slot.x + line / 2.0, slot.y + line / 2.0, slot.width - line * 1.0, slot.height - line * 1.0, arc, arc))
    g.dispose()
}

private data class LabelKey(val text: String, val color: Int, val width: Int, val height: Int)

/** Les étiquettes déjà dessinées : pendant un défilement, elles sont seulement recopiées. */
private val drawn = object : LinkedHashMap<LabelKey, BufferedImage>(64, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<LabelKey, BufferedImage>?) = size > 400
}

/** [narrow] : trois pastilles du jeu sont à droite, l'étiquette leur laisse la place. */
fun drawLabel(graphics: Graphics2D, slot: Box, value: Double?, color: Color = value?.let(::valueColor) ?: Unknown, narrow: Boolean = false) {
    val zone = labelZone(slot, narrow)
    val key = LabelKey(shortAmount(value), color.rgb, zone.width, zone.height)
    val image = synchronized(drawn) { drawn.getOrPut(key) { labelImage(key, color, labelZone(slot, true).width) } }
    graphics.drawImage(image, zone.x, zone.y, null)
}

/** Étapes d'un tour de roue, et durée de chacune en millisecondes. */
internal const val TURNS = 10
internal const val TURN = 80

/** Sans value : une roue qui tourne ([turn] : son étape), ou une croix si l'objet est reconnu mais ne vaut rien de connu. */
fun drawMark(graphics: Graphics2D, slot: Box, turn: Int?) {
    val zone = labelZone(slot, true)
    val key = LabelKey(if (turn == null) "croix" else "roue$turn", 0, zone.width, zone.height)
    val image = synchronized(drawn) { drawn.getOrPut(key) { markImage(key, turn) } }
    graphics.drawImage(image, zone.x, zone.y, null)
}

private fun markImage(key: LabelKey, turn: Int?): BufferedImage {
    val image = BufferedImage(key.width, key.height, BufferedImage.TYPE_INT_ARGB)
    val g = image.createGraphics().smooth()
    val h = minOf(key.height, key.width).toDouble()
    val edge = (h * 0.07).coerceAtLeast(1.0)
    val top = key.height - h
    g.round(0.0, top, h, h, h, Color(LABEL_EDGE))
    val color = if (turn == null) Color(0x8794A1) else Color(0x3DB8F0)
    g.paint = GradientPaint(0f, (top + edge).toFloat(), mix(color, Color.WHITE, 0.24), 0f, (top + h - edge).toFloat(), mix(color, Color.BLACK, 0.14))
    g.fill(java.awt.geom.Ellipse2D.Double(edge, top + edge, h - 2 * edge, h - 2 * edge))
    g.translate(h / 2, top + h / 2)
    g.stroke = BasicStroke((h * 0.13).toFloat(), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
    if (turn == null) {
        val r = h * 0.17
        g.color = Color.WHITE
        g.draw(java.awt.geom.Line2D.Double(-r, -r, r, r)); g.draw(java.awt.geom.Line2D.Double(-r, r, r, -r))
    } else {
        val r = h * 0.25
        g.color = Color(255, 255, 255, 80)
        g.draw(java.awt.geom.Ellipse2D.Double(-r, -r, 2 * r, 2 * r))
        g.color = Color.WHITE
        g.draw(java.awt.geom.Arc2D.Double(-r, -r, 2 * r, 2 * r, 90.0 - turn * 360.0 / TURNS, -110.0, java.awt.geom.Arc2D.OPEN))
    }
    g.dispose()
    return image
}

private fun labelImage(key: LabelKey, color: Color, narrow: Int): BufferedImage {
    val image = BufferedImage(key.width, key.height, BufferedImage.TYPE_INT_ARGB)
    val g = image.createGraphics().smooth()
    val h = key.height.toDouble()
    val size = (h * 0.8).toFloat()
    val edge = (h * 0.07).coerceAtLeast(1.0)
    val text = TextLayout(key.text, toyFont(size), g.fontRenderContext)
    val natural = text.advance + h * 0.3
    // Petite ou pleine largeur, jamais entre les deux : l'app sait ainsi où finit sa propre étiquette quand elle relit la case.
    val width = if (natural <= narrow) natural.coerceAtLeast(h * 0.9) else key.width.toDouble()
    val arc = h * 0.45
    g.round(0.0, 0.0, width, h, arc, Color(LABEL_EDGE))
    // Léger dégradé : plus clair en haut, plus profond en bas.
    g.paint = GradientPaint(0f, edge.toFloat(), mix(color, Color.WHITE, 0.24), 0f, (h - edge).toFloat(), mix(color, Color.BLACK, 0.14))
    g.fill(RoundRectangle2D.Double(edge, edge, width - 2 * edge, h - 2 * edge, arc - edge, arc - edge))
    // Des chiffres resserrés restent hauts, donc lisibles, même dans peu de place.
    val fit = ((width - 3.6 * edge) / text.advance).coerceAtMost(1.0)
    val tall = (fit / 0.62).coerceAtMost(1.0)
    val shape = text.getOutline(AffineTransform(fit, 0.0, 0.0, tall, width / 2 - text.advance * fit / 2, h / 2 + size * 0.36 * tall))
    g.color = Color(LABEL_EDGE)
    g.stroke = BasicStroke((h * 0.13).toFloat(), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
    g.clip(RoundRectangle2D.Double(0.0, 0.0, width, h, arc, arc))
    g.draw(shape)
    g.color = Color.WHITE
    g.fill(shape)
    g.dispose()
    return image
}

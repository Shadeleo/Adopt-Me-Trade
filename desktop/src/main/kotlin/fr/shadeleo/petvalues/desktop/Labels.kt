package fr.shadeleo.petvalues.desktop

import fr.shadeleo.petvalues.*
import fr.shadeleo.petvalues.Box
import java.awt.Graphics2D
import java.awt.image.BufferedImage

private data class LabelKey(val text: String, val paint: Tint?, val width: Int, val height: Int)

/** Les étiquettes déjà dessinées : pendant un défilement, elles sont seulement recopiées. */
private val drawn = object : LinkedHashMap<LabelKey, BufferedImage>(64, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<LabelKey, BufferedImage>?) = size > 400
}

private fun stamp(graphics: Graphics2D, zone: Box, text: String, paint: Tint?, draw: Pen.() -> Unit) {
    val image = synchronized(drawn) {
        drawn.getOrPut(LabelKey(text, paint, zone.width, zone.height)) {
            BufferedImage(zone.width, zone.height, BufferedImage.TYPE_INT_ARGB).apply { createGraphics().also { it.pen(draw) }.dispose() }
        }
    }
    graphics.drawImage(image, zone.x, zone.y, null)
}

/** [narrow] : trois pastilles du jeu sont à droite, l'étiquette leur laisse la place. */
fun drawLabel(graphics: Graphics2D, slot: Box, value: Double?, paint: Tint = valueTint(value ?: 0.0), narrow: Boolean = false) {
    val zone = labelZone(slot, narrow)
    val text = shortAmount(value)
    stamp(graphics, zone, text, paint) { label(zone.width.toDouble(), zone.height.toDouble(), text, paint, labelZone(slot, true).width.toDouble()) }
}

/** Voir [mark]. */
fun drawMark(graphics: Graphics2D, slot: Box, turn: Int?) {
    val zone = labelZone(slot, true)
    val side = minOf(zone.width, zone.height).toDouble()
    stamp(graphics, zone, if (turn == null) "croix" else "roue$turn", null) { keep { move(0.0, zone.height - side); mark(side, turn) } }
}

fun drawFrame(graphics: Graphics2D, panel: Box, color: Int) = graphics.pen { tradeFrame(panel, color) }
fun drawBorder(graphics: Graphics2D, slot: Box, color: Int) = graphics.pen { slotBorder(slot, color) }

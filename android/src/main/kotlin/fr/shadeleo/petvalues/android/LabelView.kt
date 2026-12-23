package fr.shadeleo.petvalues.android

import android.content.Context
import android.graphics.*
import android.os.SystemClock
import android.view.View
import fr.shadeleo.petvalues.*
import kotlin.math.abs

/** Dessine les values sur le jeu. La fenêtre laisse passer tous les appuis. */
class LabelView(context: Context) : View(context) {
    var reading: Reading? = null
        set(value) { if (field != value) { field = value; invalidate() } }

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD); textAlign = Paint.Align.CENTER }
    private val origin = IntArray(2)

    override fun onDraw(canvas: Canvas) {
        val now = reading ?: return
        getLocationOnScreen(origin)
        canvas.save()
        canvas.translate(-origin[0].toFloat(), -origin[1].toFloat())
        var turning = false
        for (slot in now.labels) when {
            slot.value != null -> value(canvas, labelZone(slot.box, slot.narrow), shortAmount(slot.value), valueColor(slot.shark ?: 0.0))
            slot.searching -> { mark(canvas, labelZone(slot.box, true), true); turning = true }
            else -> mark(canvas, labelZone(slot.box, true), false)
        }
        now.trade?.let { trade(canvas, now.area, it) }
        canvas.restore()
        if (turning) postInvalidateDelayed(80)
    }

    private fun box(canvas: Canvas, zone: RectF, color: Int, arc: Float) {
        val edge = (zone.height() * 0.07f).coerceAtLeast(1f)
        fill.shader = null; fill.color = LABEL_EDGE or OPAQUE
        canvas.drawRoundRect(zone, arc, arc, fill)
        fill.shader = LinearGradient(0f, zone.top, 0f, zone.bottom, mix(color, WHITE, 0.24), mix(color, OPAQUE, 0.14), Shader.TileMode.CLAMP)
        canvas.drawRoundRect(zone.left + edge, zone.top + edge, zone.right - edge, zone.bottom - edge, arc - edge, arc - edge, fill)
        fill.shader = null
    }

    private fun words(canvas: Canvas, words: String, x: Float, y: Float, size: Float, width: Float) {
        text.textSize = size; text.textScaleX = 1f
        text.textScaleX = (width / text.measureText(words)).coerceAtMost(1f)
        val base = y - (text.ascent() + text.descent()) / 2
        text.style = Paint.Style.STROKE; text.strokeWidth = size * 0.16f; text.strokeJoin = Paint.Join.ROUND; text.color = LABEL_EDGE or OPAQUE
        canvas.drawText(words, x, base, text)
        text.style = Paint.Style.FILL; text.color = WHITE
        canvas.drawText(words, x, base, text)
    }

    private fun value(canvas: Canvas, box: Box, words: String, color: Int) {
        val zone = RectF(box.x.toFloat(), box.y.toFloat(), box.right.toFloat(), box.bottom.toFloat())
        box(canvas, zone, color, zone.height() * 0.28f)
        words(canvas, words, zone.centerX(), zone.centerY(), zone.height() * 0.82f, zone.width() * 0.84f)
    }

    /** Une roue qui tourne tant que l'objet n'est pas reconnu, une croix s'il l'est mais n'a pas de value. */
    private fun mark(canvas: Canvas, box: Box, turning: Boolean) {
        val side = minOf(box.width, box.height).toFloat()
        val zone = RectF(box.x.toFloat(), box.bottom - side, box.x + side, box.bottom.toFloat())
        box(canvas, zone, if (turning) 0xFF3DB8F0.toInt() else 0xFF8794A1.toInt(), side / 2)
        line.strokeWidth = side * 0.13f; line.color = WHITE
        val r = side * if (turning) 0.25f else 0.17f
        val x = zone.centerX(); val y = zone.centerY()
        if (turning) canvas.drawArc(x - r, y - r, x + r, y + r, SystemClock.uptimeMillis() % 800 * 0.45f, 110f, false, line)
        else { canvas.drawLine(x - r, y - r, x + r, y + r, line); canvas.drawLine(x - r, y + r, x + r, y - r, line) }
    }

    /** Contour du trade et bandeau : ton total, ce que tu gagnes ou perds, le total de l'autre. */
    private fun trade(canvas: Canvas, grids: Box, trade: TradeResult) {
        val color = verdictColor(trade.verdict)
        val side = grids.width * 0.034f; val top = grids.width * 0.066f
        line.color = color; line.strokeWidth = grids.width * 0.009f
        val panel = RectF(grids.x - side, grids.y - top, grids.right + side, grids.bottom + grids.width * 0.12f)
        canvas.drawRoundRect(panel, side / 2, side / 2, line)
        val high = grids.width * 0.052f
        val third = grids.width * 0.17f
        val y = (panel.top - high * 1.2f).coerceAtLeast(high * 0.2f)
        val mine = trade.mine; val theirs = trade.theirs
        val gap = if (mine == null || theirs == null) "?" else (theirs - mine).let { (if (it > 0) "▲ +" else if (it < 0) "▼ −" else "= ") + formatAmount(abs(it)) }
        for ((i, part) in listOf(formatAmount(mine) to 0xFF2F80D0.toInt(), gap to color, formatAmount(theirs) to 0xFFE0862A.toInt()).withIndex()) {
            val left = grids.centerX + (i - 1.5f) * third
            val zone = RectF(left + 3, y, left + third - 3, y + high)
            box(canvas, zone, part.second, high * 0.3f)
            words(canvas, part.first, zone.centerX(), zone.centerY(), high * 0.68f, zone.width() * 0.88f)
        }
    }
}

private const val OPAQUE = 0xFF000000.toInt()

fun verdictColor(verdict: Verdict) = when (verdict) {
    Verdict.WIN, Verdict.FAIR -> 0xFF22C55E.toInt()
    Verdict.LOSE -> 0xFFEF4444.toInt()
    Verdict.INCOMPLETE -> 0xFFE0A400.toInt()
}

/** Les mêmes couleurs que sur PC : rouge à vert, violet épique, jaune légendaire. */
fun valueColor(shark: Double): Int {
    if (shark >= LEGENDARY) return 0xFFFFC21A.toInt()
    if (shark >= EPIC) return 0xFF9B3DF0.toInt()
    val steps = intArrayOf(0xFFB3261E.toInt(), 0xFFC9501A.toInt(), 0xFFB98A00.toInt(), 0xFF5F9A1E.toInt(), 0xFF15803D.toInt())
    val place = valueLevel(shark) * (steps.size - 1)
    val i = place.toInt().coerceAtMost(steps.size - 2)
    return mix(steps[i], steps[i + 1], place - i)
}

private fun mix(a: Int, b: Int, part: Double): Int {
    fun of(shift: Int) = ((a shr shift and 0xFF) * (1 - part) + (b shr shift and 0xFF) * part).toInt() shl shift
    return OPAQUE or of(16) or of(8) or of(0)
}

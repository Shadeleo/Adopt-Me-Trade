package fr.shadeleo.petvalues.android

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.SystemClock
import android.util.LruCache
import android.view.View
import fr.shadeleo.petvalues.*

/** Ce qui est posé sur le jeu. [room] : value encore possible quand le sac est ouvert depuis un trade. */
data class Overlay(val reading: Reading? = null, val room: Room? = null, val summary: TradeSummary? = null, val alert: String? = null, val system: ValueSystem = ValueSystem.SHARK, val spot: BannerSpot.Spot? = null)

/** Dessine les values sur le jeu. La fenêtre laisse passer tous les appuis. */
class LabelView(context: Context) : View(context) {
    var overlay = Overlay()
        set(value) { if (field != value) { field = value; invalidate() } }

    private data class Key(val text: String, val paint: Tint?, val width: Int, val height: Int)
    /** Les étiquettes déjà dessinées : pendant un défilement, elles sont seulement recopiées. */
    private val drawn = LruCache<Key, Bitmap>(400)
    private val origin = IntArray(2)
    private val face = context.gameFont()

    override fun onDraw(canvas: Canvas) {
        val reading = overlay.reading ?: return
        getLocationOnScreen(origin)
        canvas.save()
        canvas.translate(-origin[0].toFloat(), -origin[1].toFloat())
        val pen = AndroidPen(canvas, face)
        val turn = (SystemClock.uptimeMillis() / TURN % TURNS).toInt()
        for (slot in reading.labels) {
            val value = slot.value
            reading.fit(slot, overlay.room)?.let { pen.slotBorder(slot.box, it.border()) }
            val narrow = labelZone(slot.box, true)
            if (value != null) {
                val zone = labelZone(slot.box, slot.narrow)
                val text = shortAmount(value); val paint = valueTint(slot.shark ?: 0.0)
                stamp(canvas, zone, text, paint) { label(zone.width.toDouble(), zone.height.toDouble(), text, paint, narrow.width.toDouble()) }
            } else if (slot.unsure) {
                stamp(canvas, narrow, "?", UNSURE) { label(narrow.width.toDouble(), narrow.height.toDouble(), "?", UNSURE, narrow.width.toDouble()) }
            } else {
                val side = minOf(narrow.width, narrow.height).toDouble()
                stamp(canvas, narrow, if (slot.searching) "roue$turn" else "croix", null) { move(0.0, narrow.height - side); mark(side, turn.takeIf { slot.searching }) }
            }
        }
        reading.trade?.let { pen.tradeFrame(tradePanel(reading.area), frameColor(it.verdict)) }
        overlay.summary?.let { summary ->
            val place = bannerPlace(overlay.spot?.trade ?: reading.area, Box(0, 0, origin[0] + width, origin[1] + height), overlay.spot?.bag) ?: return@let
            pen.keep { pen.move(place.x.toDouble(), place.y.toDouble()); pen.banner(place.width.toDouble(), place.height.toDouble(), summary, overlay.alert, overlay.system) }
        }
        canvas.restore()
        if (reading.labels.any { it.searching }) postInvalidateDelayed(TURN.toLong())
    }

    private fun stamp(canvas: Canvas, zone: Box, text: String, paint: Tint?, draw: Pen.() -> Unit) {
        if (zone.width <= 0 || zone.height <= 0) return
        val key = Key(text, paint, zone.width, zone.height)
        val image = drawn[key] ?: Bitmap.createBitmap(zone.width, zone.height, Bitmap.Config.ARGB_8888).also { AndroidPen(Canvas(it), face).draw(); drawn.put(key, it) }
        canvas.drawBitmap(image, zone.x.toFloat(), zone.y.toFloat(), null)
    }
}

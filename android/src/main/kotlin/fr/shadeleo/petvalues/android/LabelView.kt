package fr.shadeleo.petvalues.android

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.os.SystemClock
import android.util.LruCache
import android.view.View
import android.view.animation.DecelerateInterpolator
import fr.shadeleo.petvalues.*
import kotlin.math.abs
import kotlin.math.pow

/** Ce qui est posé sur le jeu. [room] : value encore possible quand le sac est ouvert depuis un trade. */
data class Overlay(val reading: Reading? = null, val room: Room? = null, val summary: TradeSummary? = null, val alert: String? = null, val system: ValueSystem = ValueSystem.SHARK, val spot: BannerSpot.Spot? = null)

/** Dessine les values sur le jeu, avec les mêmes transitions que sur PC. La fenêtre laisse passer tous les appuis. */
class LabelView(context: Context) : View(context) {
    var overlay = Overlay()
        set(value) {
            if (field == value) return
            val before = field
            field = value
            appear(before.reading, value.reading)
            banner(value)
            invalidate()
        }

    private data class Key(val text: String, val paint: Tint?, val width: Int, val height: Int)
    /** Les étiquettes déjà dessinées : pendant un défilement, elles sont seulement recopiées. */
    private val drawn = LruCache<Key, Bitmap>(400)
    private val origin = IntArray(2)
    private val face = context.gameFont()
    private val ink = Paint(Paint.FILTER_BITMAP_FLAG)

    // ---- Étiquettes ----

    /** Visibilité des étiquettes du sac : elles s'effacent dès que le sac bouge, et reviennent une fois bien placées. */
    private val shade = Slide(110, 1.0, DecelerateInterpolator()) { invalidate() }
    private var still = true
    /** Quand chaque étiquette du trade est apparue, pour la faire grandir à son arrivée. */
    private var born = mapOf<Box, Long>()

    /** Mode fluide : où en est le défilement, pour dessiner les étiquettes là où les pets seront à l'affichage. */
    private val scroll = ScrollTracker()
    fun follow(reading: Reading?, at: Long) {
        if (reading == null || reading.trade != null) return scroll.reset()
        val before = scroll.moving
        scroll.update(reading.labels, at)
        if (before || scroll.moving) invalidate()
    }
    /** Une image dessinée maintenant apparaît environ deux rafraîchissements plus tard. */
    private val delay get() = (2e9 / (display?.refreshRate ?: 60f)).toLong()

    fun settle(still: Boolean) {
        this.still = still
        shade.go(if (still || overlay.reading?.trade != null) 1.0 else 0.0)
    }

    private fun appear(before: Reading?, now: Reading?) {
        val clock = SystemClock.uptimeMillis()
        if (now?.trade == null) {
            born = emptyMap()
            // Le sac vient de s'ouvrir : tout arrive en fondu.
            if (now != null && (before == null || before.trade != null)) { shade.go(0.0, animate = false); if (still) shade.go(1.0) }
            return
        }
        shade.go(1.0, animate = false)
        born = now.labels.associate { slot ->
            slot.box to (born.entries.firstOrNull { (box, _) -> abs(box.x - slot.box.x) < 9 && abs(box.y - slot.box.y) < 9 && abs(box.width - slot.box.width) < 9 }?.value ?: clock)
        }
    }

    // ---- Bandeau ----

    private class Shown(val summary: TradeSummary, val alert: String?, val system: ValueSystem, val place: Box?, val frame: Box?)
    private var shown: Shown? = null
    private var from: TradeSummary? = null
    private val change = Slide(320, 1.0, DecelerateInterpolator(1.5f)) { invalidate() }
    private val presence = Slide(200, 0.0, DecelerateInterpolator(1.5f)) { invalidate() }

    private fun banner(next: Overlay) {
        val reading = next.reading
        val summary = next.summary
        val past = shown
        if (reading == null || summary == null) {
            if (past != null) presence.go(0.0) { shown = null; from = null }
            return
        }
        getLocationOnScreen(origin)
        val place = phoneBanner(next.spot?.trade ?: reading.area, Box(0, 0, origin[0] + width, origin[1] + height), next.spot?.bag)
        if (past != null && past.system == next.system && past.summary != summary && presence.target == 1.0) {
            from = from?.toward(past.summary, change.value) ?: past.summary // repart de ce qui est affiché
            change.go(0.0, false); change.go(1.0)
        } else if (past == null || past.system != next.system) { from = null; change.go(1.0, false) }
        // Quelques pixels d'écart entre deux lectures ne doivent pas faire trembler le bandeau.
        val steady = past?.place?.takeIf { old -> place != null && abs(old.x - place.x) <= 6 && abs(old.y - place.y) <= 6 && abs(old.width - place.width) <= 6 } ?: place
        shown = Shown(summary, next.alert, next.system, steady, reading.area.takeIf { reading.trade != null })
        presence.go(1.0)
    }

    override fun onDraw(canvas: Canvas) {
        val reading = overlay.reading
        if (reading == null && shown == null) return
        getLocationOnScreen(origin)
        canvas.save()
        canvas.translate(-origin[0].toFloat(), -origin[1].toFloat())
        val pen = AndroidPen(canvas, face)
        if (reading != null && shade.value > 0) {
            canvas.save()
            reading.window?.let { canvas.clipRect(it.x, it.y, it.right, it.bottom) }
            val ahead = if (reading.trade == null) scroll.ahead(drawingTime * 1_000_000 + delay) else 0.0
            canvas.translate(0f, ahead.toFloat())
            labels(canvas, pen, reading, ahead)
            canvas.restore()
            if (scroll.moving && reading.trade == null) postInvalidateOnAnimation()
        }
        shown?.let { now ->
            val here = presence.value
            val part = change.value
            val old = from
            val tint = if (old == null) now.summary.verdict.tint() else mixed(old.verdict.tint(), now.summary.verdict.tint(), part)
            if (reading?.trade != null && now.frame != null) pen.keep {
                pen.fade(here)
                pen.tradeFrame(tradePanel(now.frame), frameColor(now.summary.verdict))
            }
            val place = now.place ?: return@let
            pen.keep {
                pen.fade(here)
                // Il arrive du bord le plus proche.
                val side = if (place.centerY < (origin[1] + height) / 2) -1 else 1
                pen.move(place.x.toDouble(), place.y + side * place.height * 0.3 * (1 - here))
                pen.banner(place.width.toDouble(), place.height.toDouble(), old?.toward(now.summary, part) ?: now.summary, now.alert, now.system, tint)
            }
        }
        canvas.restore()
    }

    private fun labels(canvas: Canvas, pen: AndroidPen, reading: Reading, ahead: Double) {
        val clock = SystemClock.uptimeMillis()
        val turn = (clock / TURN % TURNS).toInt()
        var growing = false
        val gliding = reading.trade == null && scroll.moving
        for (slot in reading.labels) {
            val value = slot.value
            // En plein défilement, une roue par case ferait clignoter tout le sac.
            if (slot.searching && gliding) continue
            val part = born[slot.box]?.let { ((clock - it) / POP).coerceIn(0.0, 1.0) } ?: 1.0
            if (part < 1) growing = true
            // En bas du sac, l'étiquette s'efface en même temps que son pet.
            val low = reading.window?.let { edge -> labelZone(slot.box).let { ((edge.bottom - it.y - ahead) / it.height).coerceIn(0.0, 1.0) } } ?: 1.0
            val alpha = shade.value * (part * 1.6).coerceAtMost(1.0) * low
            if (alpha <= 0) continue
            ink.alpha = (255 * alpha).toInt()
            reading.fit(slot, overlay.room)?.let { fit -> pen.keep { pen.fade(alpha); pen.slotBorder(slot.box, fit.border()) } }
            val narrow = labelZone(slot.box, true)
            canvas.save()
            // Elle grandit en dépassant un peu, puis se pose.
            if (part < 1) (1 + 2.4 * (part - 1).pow(3) + 1.4 * (part - 1).pow(2)).coerceAtLeast(0.0).toFloat().let { canvas.scale(it, it, narrow.centerX.toFloat(), narrow.centerY.toFloat()) }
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
            canvas.restore()
        }
        if (growing) postInvalidateOnAnimation() else if (reading.labels.any { it.searching }) postInvalidateDelayed(TURN.toLong())
    }

    private fun stamp(canvas: Canvas, zone: Box, text: String, paint: Tint?, draw: Pen.() -> Unit) {
        if (zone.width <= 0 || zone.height <= 0) return
        val key = Key(text, paint, zone.width, zone.height)
        val image = drawn[key] ?: Bitmap.createBitmap(zone.width, zone.height, Bitmap.Config.ARGB_8888).also { AndroidPen(Canvas(it), face).draw(); drawn.put(key, it) }
        canvas.drawBitmap(image, zone.x.toFloat(), zone.y.toFloat(), ink)
    }

    private companion object { const val POP = 190.0 }
}

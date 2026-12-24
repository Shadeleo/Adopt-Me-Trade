package fr.shadeleo.petvalues.android

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.TimeInterpolator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.FrameLayout
import fr.shadeleo.petvalues.*
import fr.shadeleo.petvalues.Outline
import java.io.File

fun Context.dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

private var loaded: Typeface? = null
/** La police du jeu, rangée avec le design partagé. */
fun Context.gameFont(): Typeface = loaded ?: File(cacheDir, "police.ttf").let { file ->
    Pen::class.java.getResourceAsStream(Skin.FONT)!!.use { from -> file.outputStream().use(from::copyTo) }
    Typeface.createFromFile(file).also { loaded = it }
}

/** Le design partagé, dessiné sur un Canvas. */
class AndroidPen(private val canvas: Canvas, face: Typeface) : Pen {
    private class Shape : Outline {
        val path = Path()
        override fun move(x: Double, y: Double) = path.moveTo(x.toFloat(), y.toFloat())
        override fun line(x: Double, y: Double) = path.lineTo(x.toFloat(), y.toFloat())
        override fun quad(x1: Double, y1: Double, x: Double, y: Double) = path.quadTo(x1.toFloat(), y1.toFloat(), x.toFloat(), y.toFloat())
        override fun curve(x1: Double, y1: Double, x2: Double, y2: Double, x: Double, y: Double) = path.cubicTo(x1.toFloat(), y1.toFloat(), x2.toFloat(), y2.toFloat(), x.toFloat(), y.toFloat())
        override fun close() = path.close()
        override fun box(x: Double, y: Double, w: Double, h: Double, arc: Double) =
            path.addRoundRect(x.toFloat(), y.toFloat(), (x + w).toFloat(), (y + h).toFloat(), (arc / 2).toFloat(), (arc / 2).toFloat(), Path.Direction.CW)
        // Android compte les angles dans l'autre sens.
        override fun arc(x: Double, y: Double, w: Double, h: Double, from: Double, extent: Double) =
            path.addArc(x.toFloat(), y.toFloat(), (x + w).toFloat(), (y + h).toFloat(), -from.toFloat(), -extent.toFloat())
    }

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val letters = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG).apply { typeface = face }
    private var alpha = 1.0

    private fun shape(make: Outline.() -> Unit) = Shape().apply(make).path
    private fun seen(color: Int) = if (alpha == 1.0) color else (color and 0xFFFFFF) or (((color ushr 24) * alpha).toInt() shl 24)

    override fun keep(draw: () -> Unit) {
        val before = alpha; val saved = canvas.save()
        try { draw() } finally { canvas.restoreToCount(saved); alpha = before }
    }
    override fun move(x: Double, y: Double) = canvas.translate(x.toFloat(), y.toFloat())
    override fun scale(x: Double, y: Double) = canvas.scale(x.toFloat(), y.toFloat())
    override fun turn(degrees: Double, x: Double, y: Double) = canvas.rotate(degrees.toFloat(), x.toFloat(), y.toFloat())
    override fun clip(make: Outline.() -> Unit) { canvas.clipPath(shape(make)) }
    override fun fade(alpha: Double) { this.alpha *= alpha }
    override fun fill(color: Int, make: Outline.() -> Unit) { fill.shader = null; fill.color = seen(color); canvas.drawPath(shape(make), fill) }
    override fun fill(top: Int, bottom: Int, from: Double, to: Double, make: Outline.() -> Unit) {
        fill.color = Skin.White
        fill.shader = LinearGradient(0f, from.toFloat(), 0f, to.toFloat(), seen(top), seen(bottom), Shader.TileMode.CLAMP)
        canvas.drawPath(shape(make), fill)
    }
    override fun stroke(color: Int, width: Double, make: Outline.() -> Unit) { line.color = seen(color); line.strokeWidth = width.toFloat(); canvas.drawPath(shape(make), line) }

    // Mesuré en grand : les petites tailles seraient arrondies.
    private fun clean(text: String) = text.replace('\u202F', '\u00A0')
    override fun measure(text: String, size: Double): Double { letters.textSize = 200f; return letters.measureText(clean(text)) * size / 200 }
    override fun text(text: String, x: Double, y: Double, size: Double, color: Int, edge: Int?, line: Double, wide: Double, tall: Double) {
        letters.textSize = 200f
        val words = clean(text); val path = Path()
        letters.getTextPath(words, 0, words.length, 0f, 0f, path)
        path.transform(Matrix().apply { setScale((wide * size / 200).toFloat(), (tall * size / 200).toFloat()); postTranslate(x.toFloat(), y.toFloat()) })
        if (edge != null) { this.line.color = seen(edge); this.line.strokeWidth = line.toFloat(); canvas.drawPath(path, this.line) }
        fill.shader = null; fill.color = seen(color)
        canvas.drawPath(path, fill)
    }
}

/** Dessine dans cette vue, en dp, avec le design partagé. */
fun View.pen(canvas: Canvas, draw: Pen.() -> Unit) {
    val density = resources.displayMetrics.density.toDouble()
    AndroidPen(canvas, context.gameFont()).run { keep { scale(density, density); draw() } }
}

/** Une valeur qui glisse jusqu'à sa cible. Si la cible change en route, elle repart d'où elle est. */
class Slide(private val millis: Long, start: Double = 0.0, private val ease: TimeInterpolator = AccelerateDecelerateInterpolator(), private val step: () -> Unit) {
    var value = start; private set
    var target = start; private set
    private var motion: ValueAnimator? = null

    /** [then] n'est appelé que si le mouvement va au bout. */
    fun go(next: Double, animate: Boolean = true, then: () -> Unit = {}) {
        if (next == target && animate) return
        target = next
        motion?.cancel(); motion = null
        if (!animate) { value = next; return step() }
        motion = ValueAnimator.ofFloat(value.toFloat(), next.toFloat()).apply {
            duration = millis
            interpolator = ease
            addUpdateListener { value = if (it.animatedFraction >= 1f && it.currentPlayTime >= it.duration) next else (it.animatedValue as Float).toDouble(); step() }
            addListener(object : AnimatorListenerAdapter() {
                private var stopped = false
                override fun onAnimationCancel(animation: Animator) { stopped = true }
                override fun onAnimationEnd(animation: Animator) { if (!stopped) { value = next; step(); then() } }
            })
            start()
        }
    }
}

/** Un bouton dessiné par [draw], qui reçoit à quel point il est enfoncé (de 0 à 1). */
open class DrawnButton(context: Context, name: String, action: () -> Unit, private val draw: Pen.(Double, Double, Double) -> Unit) : View(context) {
    private val press = Slide(70) { invalidate() }

    init {
        contentDescription = name
        isClickable = true
        setOnClickListener { action() }
        accessibilityDelegate = object : AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: android.view.accessibility.AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = "android.widget.Button"
            }
        }
    }

    override fun setPressed(pressed: Boolean) { super.setPressed(pressed); press.go(if (pressed) 1.0 else 0.0) }
    override fun onDraw(canvas: Canvas) {
        val density = resources.displayMetrics.density.toDouble()
        pen(canvas) { draw(width / density, height / density, press.value) }
    }
}

/** Gros bouton avec un texte, pour l'écran d'accueil. */
class TextButton private constructor(context: Context, private val title: Array<String>, paint: Tint, action: () -> Unit) :
    DrawnButton(context, "", action, { w, h, press ->
        block(0.0, 0.0, w, h, 24.0, paint, press)
        sticker(title[0], w / 2, h / 2 + 5.5 + 3 * press, 24.0, Skin.White, paint.lip, 1, w - 32)
    }) {
    constructor(context: Context, paint: Tint, action: () -> Unit) : this(context, arrayOf(""), paint, action)

    var text: String
        get() = title[0]
        set(value) { title[0] = value; contentDescription = value; invalidate() }
}

/** Ce que montre le pop-up. Sans [trade], il se réduit à ses boutons. */
data class PopupState(
    val enabled: Boolean = true, val system: ValueSystem = ValueSystem.SHARK, val banner: Boolean = true,
    val trade: TradeSummary? = null, val message: String? = null, val editing: Boolean = false, val reloading: Boolean = false,
)

/** Le panneau du pop-up : le même que sur PC, bouton pour bouton. */
class PopupPanel(context: Context, action: (PopupKey) -> Unit) : FrameLayout(context) {
    private var state = PopupState()
    private var shown: TradeSummary? = null
    private val unfold = Slide(240) { requestLayout(); invalidate() }
    private val frost = Slide(280) { keys[PopupKey.SYSTEM]?.invalidate(); invalidate() }
    private val lights = PopupKey.entries.associateWith { key -> Slide(200) { keys[key]?.invalidate() } }
    private val keys: Map<PopupKey, View> = PopupKey.entries.associateWith { key ->
        DrawnButton(context, NAMES.getValue(key), { action(key) }) { w, h, press ->
            val icon = key.icon
            if (icon == null) systemSwitch(w, h, frost.value) else iconButton(w, h, icon, mixed(key.off, key.lit, lights.getValue(key).value), press)
        }
    }

    init {
        setWillNotDraw(false)
        for ((key, view) in keys) addView(view, LayoutParams(context.dp(key.place.width), context.dp(key.place.height)))
    }

    private val hidden get() = (CARD * (1 - unfold.value)).toInt()

    override fun onMeasure(width: Int, height: Int) {
        super.onMeasure(MeasureSpec.makeMeasureSpec(context.dp(WIDE), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(context.dp(TALL - hidden), MeasureSpec.EXACTLY))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        for ((key, view) in keys) {
            val x = context.dp(key.place.x); val y = context.dp(key.place.y - if (key.low) hidden else 0)
            view.layout(x, y, x + view.measuredWidth, y + view.measuredHeight)
        }
    }

    override fun onDraw(canvas: Canvas) = pen(canvas) { panel((TALL - hidden).toDouble(), state.message, shown, unfold.value, frost.value) }

    fun update(value: PopupState) {
        if (value == state) return
        state = value
        if (value.trade != null) shown = value.trade
        unfold.go(if (value.trade != null) 1.0 else 0.0)
        frost.go(if (value.system == ValueSystem.FROST) 1.0 else 0.0)
        for ((key, on) in listOf(PopupKey.TOGGLE to value.enabled, PopupKey.BANNER to value.banner, PopupKey.EDIT to value.editing, PopupKey.RELOAD to value.reloading))
            lights.getValue(key).go(if (on) 1.0 else 0.0)
        invalidate()
    }

    private companion object {
        val NAMES = mapOf(
            PopupKey.TOGGLE to "Activer ou désactiver", PopupKey.COLLAPSE to "Réduire", PopupKey.QUIT to "Quitter", PopupKey.SYSTEM to "Passer de Shark à Frost",
            PopupKey.BANNER to "Bandeau du trade", PopupKey.RELOAD to "Mettre à jour les values", PopupKey.EDIT to "Changer la value d'un pet",
            PopupKey.DOWNLOAD to "Ouvrir et modifier la base dans Excel",
        )
    }
}

class PopupBubble(context: Context, action: () -> Unit) : View(context) {
    var state = PopupState()
        set(value) { if (field != value) { field = value; invalidate() } }

    init { contentDescription = "Ouvrir Values Adopt Me"; setOnClickListener { action() } }
    override fun onMeasure(width: Int, height: Int) = setMeasuredDimension(context.dp(BUBBLE), context.dp(BUBBLE))
    override fun onDraw(canvas: Canvas) = pen(canvas) { bubble(state.enabled, state.trade?.verdict) }
}

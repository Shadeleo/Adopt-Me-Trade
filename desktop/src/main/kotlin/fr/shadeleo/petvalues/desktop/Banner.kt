package fr.shadeleo.petvalues.desktop

import fr.shadeleo.petvalues.*
import fr.shadeleo.petvalues.Box
import java.awt.*
import javax.swing.JComponent
import javax.swing.JFrame
import javax.swing.Timer
import kotlin.math.abs
import kotlin.math.roundToInt

internal fun drawBanner(graphics: Graphics, width: Int, height: Int, summary: TradeSummary, alert: String?, system: ValueSystem = ValueSystem.SHARK, tint: Tint? = null) =
    graphics.pen { banner(width.toDouble(), height.toDouble(), summary, alert, system, tint) }

/** Relie la lecture du trade au bandeau. */
class TradeDisplay(private val banner: TradeBanner = TradeBanner()) {
    val window get() = banner.window
    private val watch = TradeWatch()
    private val spot = BannerSpot()
    private var seenAt = 0L

    /** [waiting] : le trade en cours quand [reading] est le sac ouvert pour choisir un pet. */
    fun update(area: ScreenArea?, reading: Reading?, system: ValueSystem, visible: Boolean = true, waiting: Reading? = null) {
        if (reading?.settling == true && reading.trade != null) return // le bandeau garde son dernier résultat sûr
        val alert = watch.update(waiting ?: reading, System.nanoTime() / 1_000_000)
        val summary = (waiting ?: reading)?.summary(system)
        if (area != null && reading != null && summary != null && visible) {
            seenAt = System.nanoTime()
            banner.show(area, spot.update(reading, waiting), summary, alert, system)
        } else {
            banner.hide()
            if (System.nanoTime() - seenAt > TradeMemory.GAP * 1_000_000) spot.reset()
        }
        last = summary to alert
    }

    var last: Pair<TradeSummary?, String?> = null to null; private set
}

/** Une étape entre deux résultats : les nombres défilent et la barre glisse. À l'arrivée, c'est exactement [next]. */
internal fun TradeSummary.toward(next: TradeSummary, part: Double): TradeSummary {
    if (part >= 1) return next
    fun between(a: Double, b: Double) = a + (b - a) * part
    fun amount(a: Double, b: Double, text: String) = if (a == b || '?' in text) text else formatAmount(Math.round(between(a, b) * 100) / 100.0)
    return next.copy(
        mine = amount(mineTotal, next.mineTotal, next.mine), theirs = amount(theirTotal, next.theirTotal, next.theirs),
        balance = next.balance?.let { end -> balance?.let { Math.round(between(it, end) * 100) / 100.0 } ?: end },
        share = next.share?.let { end -> between(share ?: 0.5, end) },
    )
}

/** Bandeau au-dessus du trade. Les clics le traversent ; sinon, il s'efface sous la souris. */
class TradeBanner {
    private var content: Triple<TradeSummary, String?, ValueSystem>? = null
    private var hovered = false
    private var before: TradeSummary? = null
    private val change = Slide(320, Ease.OUT, 1.0) { canvas.repaint() }
    private val presence = Slide(200, Ease.OUT) { canvas.repaint() }
    private val canvas: JComponent = object : JComponent() {
        override fun paintComponent(graphics: Graphics) {
            val (summary, alert, system) = content ?: return
            if (hovered) return
            val g = graphics.create() as Graphics2D
            val here = presence.value
            if (here < 1) {
                g.composite = AlphaComposite.getInstance(AlphaComposite.SRC_OVER, here.toFloat().coerceIn(0f, 1f))
                g.translate(0.0, -height * 0.3 * (1 - here)) // il descend de derrière le haut
            }
            val old = before
            if (old == null) drawBanner(g, width, height, summary, alert, system)
            else {
                val part = change.value
                drawBanner(g, width, height, old.toward(summary, part), alert, system, mixed(old.verdict.tint(), summary.verdict.tint(), part))
            }
            g.dispose()
        }
    }
    val window: JFrame = overlayWindow("Values Adopt Me - bandeau", canvas)
    private var through = false
    private val hover = Timer(40) {
        val now = !through && MouseInfo.getPointerInfo()?.location?.let(window.bounds::contains) == true
        if (now != hovered) { hovered = now; canvas.repaint() }
    }

    fun show(area: ScreenArea, spot: BannerSpot.Spot, summary: TradeSummary, alert: String?, system: ValueSystem) {
        fun java(box: Box) = Box(
            area.bounds.x + (box.x / area.scale).roundToInt(), area.bounds.y + (box.y / area.scale).roundToInt(),
            (box.width / area.scale).roundToInt(), (box.height / area.scale).roundToInt(),
        )
        val screen = area.bounds
        val place = bannerPlace(java(spot.trade), Box(screen.x, screen.y, screen.width, screen.height), spot.bag?.let(::java))?.let { Rectangle(it.x, it.y, it.width, it.height) } ?: return hide()
        val old = window.bounds
        // Un pixel d'écart entre deux lectures ne doit pas faire trembler le bandeau.
        val still = window.isVisible && abs(old.x - place.x) <= 3 && abs(old.y - place.y) <= 3 && abs(old.width - place.width) <= 3
        val next = Triple(summary, alert, system)
        if (still && next == content && presence.target == 1.0) return
        val past = content
        if (past != null && past.third == system && past.first != summary && presence.target == 1.0) {
            before = before?.toward(past.first, change.value) ?: past.first // repart de ce qui est affiché
            change.go(0.0, false); change.go(1.0)
        } else if (past == null || past.third != system) { before = null; change.go(1.0, false) }
        content = next
        if (!still) window.bounds = place
        window.isVisible = true
        presence.go(1.0)
        if (!through) through = letClicksThrough(window)
        hover.start()
        canvas.repaint()
    }

    fun hide() {
        if (!window.isVisible || presence.target == 0.0) return
        hover.stop()
        presence.go(0.0) {
            content = null
            before = null
            hovered = false
            canvas.paintImmediately(0, 0, canvas.width, canvas.height)
            window.isVisible = false
        }
    }
}

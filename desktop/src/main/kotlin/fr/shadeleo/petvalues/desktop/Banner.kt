package fr.shadeleo.petvalues.desktop

import fr.shadeleo.petvalues.*
import fr.shadeleo.petvalues.Box
import java.awt.*
import java.awt.geom.Ellipse2D
import java.awt.geom.RoundRectangle2D
import javax.swing.JComponent
import javax.swing.JFrame
import javax.swing.Timer
import kotlin.math.abs
import kotlin.math.roundToInt

private const val WIDTH = 600.0
private const val FULL = 92.0
private const val SMALL = 56.0

internal fun Verdict.paint() = when (this) {
    Verdict.WIN, Verdict.FAIR -> Toy.Green
    Verdict.LOSE -> Toy.Red
    Verdict.INCOMPLETE -> Toy.Yellow
}

internal fun Verdict.icon() = when (this) {
    Verdict.WIN -> Icon.UP
    Verdict.LOSE -> Icon.DOWN
    Verdict.FAIR -> Icon.EQUAL
    Verdict.INCOMPLETE -> null
}

/** Le vrai signe moins manque dans certaines polices rondes. */
private val MINUS = if (toyFont(12f).canDisplay('−')) "−" else "–"

/** « +25 », « −20 », ou « ? 1 » s'il reste un objet inconnu. */
internal fun TradeSummary.score(): String {
    val gain = balance ?: return if (unknown > 0) "? $unknown" else "…"
    if (verdict == Verdict.INCOMPLETE) return "…"
    return if (gain < 0) MINUS + formatAmount(-gain) else "+" + formatAmount(gain)
}

/**
 * Place du bandeau, au-dessus du panneau de trade et de ses pseudos, sans jamais toucher les cases.
 * [trade] et [screen] sont dans les mêmes unités. Null s'il n'y a pas la place.
 */
fun bannerPlace(trade: Rectangle, screen: Rectangle): Rectangle? {
    val unit = trade.width / WIDTH
    val limit = trade.y - 4 * unit
    val height = listOf(FULL, SMALL).map { it * unit }.firstOrNull { screen.y + it <= limit } ?: return null
    // 8,5 % de la largeur : hauteur du bord du panneau, avec les pseudos et notre contour.
    val y = maxOf(screen.y.toDouble(), trade.y - trade.width * 0.085 - height)
    return Rectangle(trade.x, minOf(y, limit - height).roundToInt(), trade.width, height.roundToInt())
}

/** Flèche et écart, en blanc sur le bouton de couleur. */
internal fun drawScore(g: Graphics2D, summary: TradeSummary, middle: Double, line: Double, size: Float, room: Double) {
    val score = summary.score()
    val icon = summary.verdict.icon()
    val lip = summary.verdict.paint().lip
    val mark = if (icon == null) 0.0 else size * 1.0
    val space = if (icon == null) 0.0 else size * 0.3
    val wide = minOf(room - mark - space, g.getFontMetrics(toyFont(size)).stringWidth(score).toDouble())
    val start = middle - (wide + mark + space) / 2
    icon?.paint(g, start, line - size * 0.86 + 1.5, mark, lip)
    icon?.paint(g, start, line - size * 0.86, mark, Color.WHITE)
    g.sticker(score, start + mark + space, line, size, Color.WHITE, lip, 0, room - mark - space)
}

internal fun drawBanner(graphics: Graphics, width: Int, height: Int, summary: TradeSummary, alert: String?, system: ValueSystem = ValueSystem.SHARK, tint: Paint3D? = null) {
    val g = graphics.smooth()
    g.scale(width / WIDTH, width / WIDTH)
    val tall = height / (width / WIDTH) > (FULL + SMALL) / 2
    val bottom = if (tall) FULL else SMALL
    val middle = WIDTH / 2
    val paint = tint ?: summary.verdict.paint()
    g.round(0.0, 3.0, WIDTH, bottom - 3, 34.0, Toy.Deep)
    g.round(0.0, 0.0, WIDTH, bottom - 4, 34.0, Toy.Frame)
    g.round(5.0, 5.0, WIDTH - 10, bottom - 14, 26.0, Toy.Sky)

    // Toi à gauche, l'autre à droite, comme dans le jeu. Chaque total est dans sa case blanche.
    val top = if (tall) 11.0 else 9.0
    val tile = if (tall) 46.0 else 34.0
    val unit = if (system == ValueSystem.SHARK) Icon.SHARK else Icon.FROST
    for ((side, text) in listOf(0 to summary.mine, 1 to summary.theirs)) {
        val x = if (side == 0) 12.0 else WIDTH - 12 - 192
        g.cell(x, top, 192.0, tile, 20.0, line = 2.5)
        val who = tile - 12
        val badge = if (side == 0) x + 7 else x + 192 - 7 - who
        g.color = if (side == 0) Toy.Frame else Toy.Orange.face
        g.fill(Ellipse2D.Double(badge, top + 6, who, who))
        (if (side == 0) Icon.PERSON else Icon.PEOPLE).paint(g, badge + who * 0.2, top + 6 + who * 0.18, who * 0.6, Color.WHITE)
        val size = if (tall) 29f else 24f
        val room = 192 - who - 22 - 28.0
        val wide = minOf(room, g.getFontMetrics(toyFont(size)).stringWidth(text).toDouble())
        val center = if (side == 0) x + who + 7 + (192 - who - 7) / 2 else x + (192 - who - 7) / 2
        unit.paint(g, center - (wide + 26) / 2, top + tile / 2 - 10, 20.0, Toy.Frame)
        g.sticker(text, center - (wide + 26) / 2 + 26, top + tile / 2 + size * 0.36, size, Toy.Ink, null, 0, room)
    }

    val small = !tall && alert != null
    g.block(middle - 90, if (tall) 8.0 else 7.0, 180.0, if (tall) 54.0 else 38.0, 22.0, if (small) Toy.Yellow else paint)
    if (small) {
        Icon.WARNING.paint(g, middle - 82, 14.0, 20.0, Toy.Ink)
        g.sticker("Pet retiré !", middle - 54, 30.5, 19f, Toy.Ink, null, 0, 136.0)
    } else drawScore(g, summary, middle, if (tall) 43.0 else 34.0, if (tall) 30f else 24f, 164.0)

    if (tall) {
        if (alert != null) {
            g.block(50.0, 60.0, WIDTH - 100, 27.0, 18.0, Toy.Yellow)
            Icon.WARNING.paint(g, 62.0, 63.0, 18.0, Toy.Ink)
            g.sticker(alert, middle + 8, 77.5, 14f, Toy.Ink, null, 1, WIDTH - 180)
        } else {
            // Tir à la corde : bleu pour ton offre, orange pour la sienne, le repère montre l'équilibre.
            val y = 65.0; val h = 12.0; val left = 14.0; val long = WIDTH - 28
            g.round(left, y, long, h, h, Color.WHITE)
            summary.share?.let { share ->
                val bar = g.create() as Graphics2D
                bar.clip(RoundRectangle2D.Double(left + 2, y + 2, long - 4, h - 4, h - 4, h - 4))
                bar.color = Toy.Orange.face
                bar.fill(Rectangle(left.toInt(), y.toInt(), long.toInt() + 1, h.toInt()))
                bar.color = Toy.Frame
                bar.fill(java.awt.geom.Rectangle2D.Double(left, y, long * share, h))
                bar.color = Color(255, 255, 255, 80)
                bar.fill(java.awt.geom.Rectangle2D.Double(left, y + 2, long, 3.0))
                bar.dispose()
            }
            g.round(middle - 3.5, y - 2, 7.0, h + 4, 5.0, Toy.Ink)
            g.round(middle - 1.5, y, 3.0, h, 3.0, Color.WHITE)
        }
    }
    g.dispose()
}

/** Relie la lecture du trade au bandeau. */
class TradeDisplay(private val banner: TradeBanner = TradeBanner()) {
    val window get() = banner.window
    private val watch = TradeWatch()

    /** [waiting] : le trade en cours quand [reading] est le sac ouvert pour choisir un pet. */
    fun update(area: ScreenArea?, reading: Reading?, system: ValueSystem, visible: Boolean = true, waiting: Reading? = null) {
        if (reading?.settling == true && reading.trade != null) return // le bandeau garde son dernier résultat sûr
        val alert = watch.update(waiting ?: reading, System.nanoTime() / 1_000_000)
        val summary = (waiting ?: reading)?.summary(system)
        if (area != null && reading != null && summary != null && visible) banner.show(area, reading.area, summary, alert, system) else banner.hide()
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
                val a = old.verdict.paint(); val b = summary.verdict.paint(); val part = change.value
                drawBanner(g, width, height, old.toward(summary, part), alert, system, Paint3D(mix(a.face, b.face, part), mix(a.lip, b.lip, part)))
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

    fun show(area: ScreenArea, trade: Box, summary: TradeSummary, alert: String?, system: ValueSystem) {
        val zone = Rectangle(
            area.bounds.x + (trade.x / area.scale).roundToInt(), area.bounds.y + (trade.y / area.scale).roundToInt(),
            (trade.width / area.scale).roundToInt(), (trade.height / area.scale).roundToInt(),
        )
        val place = bannerPlace(zone, area.bounds) ?: return hide()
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

package fr.shadeleo.petvalues.desktop

import fr.shadeleo.petvalues.*
import java.awt.*
import java.awt.geom.Ellipse2D
import java.awt.geom.RoundRectangle2D
import javax.swing.*
import kotlin.math.abs
import kotlin.math.sin

internal val Ink = Color(0x1D2433)
internal val Muted = Color(0x566074)
internal val Soft = Color(0xEDF0F5)
internal val Good = Color(0x137A48)
internal val Bad = Color(0xB3261E)

private val family = "Segoe UI".takeIf { it in GraphicsEnvironment.getLocalGraphicsEnvironment().availableFontFamilyNames } ?: Font.DIALOG
internal fun uiFont(style: Int, size: Float): Font = Font(family, style, 1).deriveFont(size)

internal fun label(size: Int, bold: Boolean = false) = JLabel().apply {
    font = uiFont(if (bold) Font.BOLD else Font.PLAIN, size.toFloat())
}

/** Bouton arrondi avec un texte. */
class PopupButton(action: () -> Unit) : JButton() {
    init {
        plain(action)
        font = uiFont(Font.BOLD, 15f)
    }

    override fun paintComponent(graphics: Graphics) {
        val g = graphics.smooth()
        g.color = if (model.isPressed) background.darker() else background
        g.fill(RoundRectangle2D.Double(0.0, 0.0, width.toDouble(), height.toDouble(), 20.0, 20.0))
        g.dispose()
        super.paintComponent(graphics)
    }
}

internal fun JButton.plain(action: () -> Unit) {
    isContentAreaFilled = false
    isBorderPainted = false
    isFocusPainted = false
    isFocusable = false
    margin = Insets(0, 0, 0, 0)
    cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
    addActionListener { action() }
}

/** Gros bouton en relief avec une icône. Son nom n'apparaît que si la souris reste dessus. */
class IconButton(private val icon: Icon, name: String, action: () -> Unit) : JButton() {
    private val press = Slide(70, Ease.OUT) { repaint() }
    private val glow = Slide(130, Ease.OUT) { repaint() }
    private val light = Slide(200) { repaint() }

    /** Allumé : vert. Éteint : [off]. */
    var on = false
        set(value) { field = value; light.go(if (value) 1.0 else 0.0, isShowing) }
    internal var off = Toy.Grey
    internal var lit = Toy.Green

    init {
        plain(action)
        rename(name)
        model.addChangeListener {
            press.go(if (model.isPressed && model.isArmed) 1.0 else 0.0, isShowing)
            glow.go(if (model.isRollover) 1.0 else 0.0, isShowing)
        }
    }

    fun rename(name: String) {
        toolTipText = name
        getAccessibleContext().accessibleName = name
    }

    override fun paintComponent(graphics: Graphics) {
        val g = graphics.smooth()
        val paint = Paint3D(mix(off.face, lit.face, light.value), mix(off.lip, lit.lip, light.value))
        g.block(0.0, 0.0, width.toDouble(), height.toDouble(), 14.0, paint, press.value, glow.value)
        val size = height * (0.54 + 0.05 * glow.value - 0.03 * press.value)
        val y = (height - 4 - size) / 2 + 3 * press.value
        icon.paint(g, (width - size) / 2, y + 1.5, size, paint.lip) // ombre de l'icône
        icon.paint(g, (width - size) / 2, y, size, Color.WHITE)
        g.dispose()
    }
}

/** Ce que font les boutons du pop-up. */
class PopupActions(
    val toggle: () -> Unit = {}, val reload: () -> Unit = {}, val edit: () -> Unit = {}, val download: () -> Unit = {},
    val system: () -> Unit = {}, val banner: () -> Unit = {},
    val expand: () -> Unit = {}, val collapse: () -> Unit = {}, val quit: () -> Unit = {},
)

/**
 * Tout ce que montre le pop-up. Sans [trade], il se réduit à ses boutons.
 * [message] : information courte et passagère. [date] : jour des values, visible sur le bouton recharger.
 */
data class PopupState(
    val enabled: Boolean = true, val system: ValueSystem = ValueSystem.SHARK, val banner: Boolean = true,
    val trade: TradeSummary? = null,
    val message: String? = null, val date: String = "",
    /** Le joueur doit cliquer sur le pet à corriger. */
    val editing: Boolean = false, val reloading: Boolean = false,
)

class Popup(actions: PopupActions) {
    private var state = PopupState()
    var pictures = Pictures()

    val bubble: JButton = object : JButton() {
        override fun paintComponent(graphics: Graphics) {
            val g = graphics.smooth()
            val verdict = state.trade?.verdict
            val paint = if (!state.enabled) Toy.Grey else verdict?.paint() ?: Toy.Blue
            val size = width - 4.0
            g.color = paint.lip
            g.fill(Ellipse2D.Double(2.0, 4.0, size, size - 2))
            g.color = Color.WHITE
            g.fill(Ellipse2D.Double(2.0, 1.0, size, size - 2))
            g.color = paint.face
            g.fill(Ellipse2D.Double(6.0, 5.0, size - 8, size - 10))
            g.color = Color(255, 255, 255, 60)
            g.fill(Ellipse2D.Double(12.0, 7.0, size - 20, size * 0.4))
            val icon = if (!state.enabled) Icon.POWER else if (verdict == null) Icon.PAW else verdict.icon()
            if (icon != null) {
                icon.paint(g, width / 2 - 15.0, height / 2 - 15.0, 30.0, paint.lip)
                icon.paint(g, width / 2 - 15.0, height / 2 - 17.0, 30.0, Color.WHITE)
            } else g.sticker("?", width / 2.0, height / 2 + 9.0, 30f, Color.WHITE, paint.lip, 1, 40.0)
            g.dispose()
        }
    }.apply {
        plain(actions.expand)
        preferredSize = Dimension(64, 64)
        getAccessibleContext().accessibleName = "Ouvrir Values Adopt Me"
    }
    val toggle = IconButton(Icon.POWER, "Activer ou désactiver", actions.toggle)
    val system = SystemSwitch(actions.system)
    val banner = IconButton(Icon.BANNER, "Bandeau du trade", actions.banner)
    val reload = IconButton(Icon.RELOAD, "Recharger les values", actions.reload).apply { off = Toy.Blue }
    val edit = IconButton(Icon.EDIT, "Changer la value d'un pet", actions.edit).apply { off = Toy.Orange; lit = Toy.Yellow }
    val download = IconButton(Icon.DOWNLOAD, "Ouvrir et modifier la base dans Excel", actions.download).apply { off = Toy.Blue }
    val collapse = IconButton(Icon.MINUS, "Réduire", actions.collapse).apply { off = Toy.Blue }
    val quit = IconButton(Icon.CLOSE, "Quitter", actions.quit).apply { off = Toy.Red }
    /** Petit rebond des chiffres quand on passe de Shark à Frost. */
    private val bounce = Slide(280) { panel.repaint() }
    /** 1 quand il y a un trade à montrer ; sinon le panneau se replie sur ses boutons. */
    private val unfold = Slide(240, Ease.OUT) { arrange() }
    /** Le dernier trade montré : il reste visible pendant que le panneau se replie. */
    private var shown: TradeSummary? = null
    /** Le panneau s'ouvre vers le haut : il garde alors son bas en place. */
    var upwards = false
        set(value) { field = value; arrange() }

    val panel: JPanel = object : JPanel(null) {
        override fun paintComponent(graphics: Graphics) {
            val g = graphics.smooth()
            g.slab(7.0, 15.0, width - 14.0, height - 30.0, -4.0)
            g.round(8.0, 8.0, width - 16.0, height - 16.0, 30.0, Color.WHITE)
            g.round(11.0, 11.0, width - 22.0, height - 22.0, 25.0, Toy.Sky)
            // En-tête bleu, comme le haut du sac.
            val head = g.create() as Graphics2D
            head.clip(RoundRectangle2D.Double(11.0, 11.0, width - 22.0, height - 22.0, 25.0, 25.0))
            head.color = Toy.Frame
            head.fillRect(0, 0, width, 60)
            head.color = Color(255, 255, 255, 40)
            for (x in 0..width step 26) head.fill(Ellipse2D.Double(x.toDouble(), if (x / 26 % 2 == 0) 18.0 else 38.0, 9.0, 9.0))
            head.dispose()
            val message = state.message
            if (message != null) g.sticker(message, 66.0, 41.0, 14f, Color.WHITE, Toy.Deep, 0, 124.0)
            else {
                Icon.PAW.paint(g, 68.0, 23.0, 24.0, Color.WHITE)
                g.sticker("Values", 98.0, 42.0, 20f, Color.WHITE, Toy.Deep, 0, 92.0)
            }
            if (unfold.value > 0) {
                val inside = g.create() as Graphics2D
                inside.clipRect(0, 64, width, (120 * unfold.value).toInt())
                inside.composite = AlphaComposite.getInstance(AlphaComposite.SRC_OVER, unfold.value.toFloat().coerceIn(0f, 1f))
                drawCard(inside, Rectangle(20, 68, 264, 114))
                inside.dispose()
            }
            g.dispose()
        }
    }.apply { isOpaque = false; preferredSize = Dimension(WIDE, TALL) }

    /** Place des boutons et du panneau pendant qu'il se plie ou se déplie. */
    private fun arrange() {
        val hidden = (CARD * (1 - unfold.value)).toInt()
        panel.setBounds(0, if (upwards) hidden else 0, WIDE, TALL - hidden)
        for (button in listOf(system, banner, reload, edit, download)) button.setLocation(button.x, 192 - hidden)
        (panel.parent ?: panel).repaint()
    }

    init {
        fun place(component: JComponent, x: Int, y: Int, w: Int, h: Int) { component.setBounds(x, y, w, h); panel.add(component) }
        place(toggle, 20, 17, 38, 38)
        place(collapse, 202, 17, 38, 38)
        place(quit, 246, 17, 38, 38)
        place(system, 20, 192, 88, 42)
        listOf(banner, reload, edit, download).forEachIndexed { i, button -> place(button, 116 + i * 43, 192, 39, 42) }
        arrange()
    }

    /** Au centre : les deux totaux du trade et son résultat. */
    private fun drawCard(g: Graphics2D, card: Rectangle) {
        val trade = shown ?: return
        val x = card.x.toDouble(); val y = card.y.toDouble()
        val grow = 1 + 0.16 * abs(sin(bounce.value * Math.PI))
        g.cell(x, y, card.width.toDouble(), card.height.toDouble(), 26.0)
        for ((side, text) in listOf(0 to trade.mine, 1 to trade.theirs)) {
            val left = x + 10 + side * 126
            g.round(left, y + 10, 118.0, 42.0, 18.0, Toy.Sky)
            (if (side == 0) Icon.PERSON else Icon.PEOPLE).paint(g, left + 8, y + 20, 22.0, Toy.Frame)
            g.sticker(text, left + 74, y + 39, (21 * grow).toFloat(), Toy.Ink, null, 1, 76.0)
        }
        g.block(x + 32, y + 58, 200.0, 46.0, 20.0, trade.verdict.paint())
        drawScore(g, trade, card.centerX, y + 88, 25f, 176.0)
    }

    fun update(value: PopupState) {
        val busy = value.enabled && value.trade != null
        if (busy) shown = value.trade
        unfold.go(if (busy) 1.0 else 0.0, panel.isShowing)
        state = value
        toggle.on = value.enabled
        system.frost = value.system == ValueSystem.FROST
        bounce.go(if (value.system == ValueSystem.FROST) 1.0 else 0.0, panel.isShowing)
        banner.on = value.banner
        edit.on = value.editing
        reload.on = value.reloading
        reload.rename("Recharger les values" + if (value.date.isEmpty()) "" else " (${value.date})")
        bubble.repaint()
        panel.repaint()
    }
}

/** Taille du panneau ouvert, et hauteur de sa partie centrale, repliée quand il n'y a rien à montrer. */
internal const val WIDE = 304
internal const val TALL = 256
private const val CARD = 122
internal const val BUBBLE = 64

/** La bulle et le panneau dans une même fenêtre : l'un grandit depuis l'autre, sans que la fenêtre change de place. */
internal class PopupStage(private val popup: Popup) : JPanel(null) {
    var left = false; private set
    private var pictures: Pair<java.awt.image.BufferedImage, java.awt.image.BufferedImage>? = null
    private val slide = Slide(230, Ease.OUT) { repaint() }
    /** Petit rebond à l'apparition, et disparition en rétrécissant. */
    private val presence = Slide(240, Ease.POP, 1.0) { repaint() }
    val offset get() = Point(if (left) WIDE - BUBBLE else 0, if (popup.upwards) TALL - BUBBLE else 0)

    init {
        isOpaque = false
        preferredSize = Dimension(WIDE, TALL)
        add(popup.bubble); add(popup.panel)
        corner(left = false, up = false)
        settle(false)
    }

    /** Le coin où se trouve la bulle : le panneau s'ouvre vers l'intérieur de l'écran. */
    fun corner(left: Boolean, up: Boolean) {
        this.left = left
        popup.upwards = up
        popup.bubble.setBounds(offset.x, offset.y, BUBBLE, BUBBLE)
    }

    private fun settle(open: Boolean) {
        pictures = null
        popup.panel.isVisible = open
        popup.bubble.isVisible = !open
        repaint()
    }

    private fun snap() {
        val scale = graphicsConfiguration?.defaultTransform?.scaleX ?: 1.0
        pictures = popup.bubble.picture(scale) to popup.panel.picture(scale)
        popup.panel.isVisible = false; popup.bubble.isVisible = false
    }

    fun open(value: Boolean) {
        if (!isShowing) { slide.go(if (value) 1.0 else 0.0, false); return settle(value) }
        snap()
        slide.go(if (value) 1.0 else 0.0) { settle(value) }
    }

    fun appear() { presence.go(0.0, false); presence.go(1.0) }
    fun vanish(then: () -> Unit) { snap(); presence.go(0.0) { then() } }

    override fun paint(graphics: Graphics) {
        val g = graphics.smooth()
        val x = offset.x + BUBBLE / 2.0; val y = offset.y + BUBBLE / 2.0
        val here = presence.value
        if (here != 1.0) { g.translate(x, y); g.scale(maxOf(0.01, here), maxOf(0.01, here)); g.translate(-x, -y) }
        val images = pictures
        if (images == null) super.paint(g) else {
            val open = slide.value
            val (bubble, panel) = images
            g.popped(panel, popup.panel.x, popup.panel.y, popup.panel.width, popup.panel.height, x, y, 0.2 + 0.8 * open, open * 1.5)
            g.popped(bubble, offset.x, offset.y, BUBBLE, BUBBLE, x, y, 1 + 0.5 * open, 1 - open * 2.2)
        }
        g.dispose()
    }
}

internal fun drawLetters(g: Graphics2D, badges: Badges?, x: Double, y: Double) = badges.letters().forEachIndexed { i, (letter, color) ->
    g.color = color
    g.fill(Ellipse2D.Double(x + i * 27, y, 22.0, 22.0))
    g.text(letter, x + i * 27 + 11, y + 16, 13f, Color.WHITE, 1, 18.0)
}

/** Les pastilles du jeu : M violet, N vert, F bleu, R rose. */
private fun Badges?.letters(): List<Pair<String, Color>> = this?.let {
    listOfNotNull(
        when (growth) { Growth.MEGA -> "M" to Color(0x7A3FF2); Growth.NEON -> "N" to Color(0x5FA82B); Growth.NORMAL -> null },
        ("F" to Color(0x2F8FD0)).takeIf { fly }, ("R" to Color(0xE0367F)).takeIf { ride },
    )
}.orEmpty()

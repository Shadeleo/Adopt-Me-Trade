package fr.shadeleo.petvalues.desktop

import fr.shadeleo.petvalues.*
import fr.shadeleo.petvalues.Box
import java.awt.*
import javax.swing.*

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
class IconButton(private val icon: fr.shadeleo.petvalues.Icon, name: String, action: () -> Unit) : JButton() {
    private val press = Slide(70, Ease.OUT) { repaint() }
    private val glow = Slide(130, Ease.OUT) { repaint() }
    private val light = Slide(200) { repaint() }

    /** Allumé : vert. Éteint : [off]. */
    var on = false
        set(value) { field = value; light.go(if (value) 1.0 else 0.0, isShowing) }
    internal var off = Skin.Grey
    internal var lit = Skin.Green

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

    override fun paintComponent(graphics: Graphics) =
        graphics.pen { iconButton(width.toDouble(), height.toDouble(), icon, mixed(off, lit, light.value), press.value, glow.value) }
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
        override fun paintComponent(graphics: Graphics) = graphics.pen { bubble(state.enabled, state.trade?.verdict) }
    }.apply {
        plain(actions.expand)
        preferredSize = Dimension(64, 64)
        getAccessibleContext().accessibleName = "Ouvrir Values Adopt Me"
    }
    private fun key(key: PopupKey, name: String, action: () -> Unit) = IconButton(key.icon!!, name, action).apply { off = key.off; lit = key.lit }
    val toggle = key(PopupKey.TOGGLE, "Activer ou désactiver", actions.toggle)
    val system = SystemSwitch(actions.system)
    val banner = key(PopupKey.BANNER, "Bandeau du trade", actions.banner)
    val reload = key(PopupKey.RELOAD, "Mettre à jour les values", actions.reload)
    val edit = key(PopupKey.EDIT, "Changer la value d'un pet", actions.edit)
    val download = key(PopupKey.DOWNLOAD, "Ouvrir et modifier la base dans Excel", actions.download)
    val collapse = key(PopupKey.COLLAPSE, "Réduire", actions.collapse)
    val quit = key(PopupKey.QUIT, "Quitter", actions.quit)
    private val buttons = mapOf(PopupKey.TOGGLE to toggle, PopupKey.COLLAPSE to collapse, PopupKey.QUIT to quit, PopupKey.SYSTEM to system,
        PopupKey.BANNER to banner, PopupKey.RELOAD to reload, PopupKey.EDIT to edit, PopupKey.DOWNLOAD to download)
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
        override fun paintComponent(graphics: Graphics) = graphics.pen { panel(height.toDouble(), state.message, shown, unfold.value, bounce.value) }
    }.apply { isOpaque = false; preferredSize = Dimension(WIDE, TALL) }

    /** Place des boutons et du panneau pendant qu'il se plie ou se déplie. */
    private fun arrange() {
        val hidden = (CARD * (1 - unfold.value)).toInt()
        panel.setBounds(0, if (upwards) hidden else 0, WIDE, TALL - hidden)
        for ((key, button) in buttons) if (key.low) button.setLocation(key.place.x, key.place.y - hidden)
        (panel.parent ?: panel).repaint()
    }

    init {
        for ((key, button) in buttons) { key.place.run { button.setBounds(x, y, width, height) }; panel.add(button) }
        arrange()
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
        reload.rename("Mettre à jour les values" + if (value.date.isEmpty()) "" else " (${value.date})")
        bubble.repaint()
        panel.repaint()
    }
}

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

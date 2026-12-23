package fr.shadeleo.petvalues.desktop

import fr.shadeleo.petvalues.*
import fr.shadeleo.petvalues.Box
import fr.shadeleo.petvalues.Frame
import java.awt.*
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.awt.event.KeyEvent
import java.awt.geom.Rectangle2D
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage
import javax.swing.*
import javax.swing.event.DocumentEvent
import javax.swing.event.DocumentListener
import kotlin.math.roundToInt

/** Attend un clic sur un pet du jeu. Pendant ce temps, le clic n'arrive pas dans le jeu. */
class PetPicker(private val current: () -> Pair<ScreenArea, Reading>?, private val onPick: (SlotValue?) -> Unit) {
    private var ring: Rectangle2D.Double? = null
    private var ringFrom: Rectangle2D.Double? = null
    private val slide = Slide(110, Ease.OUT, 1.0) { canvas.repaint() }
    private val canvas: JComponent = object : JComponent() {
        override fun paintComponent(graphics: Graphics) {
            // Presque invisible, mais assez pour recevoir la souris.
            graphics.color = Color(0, 0, 0, 2)
            graphics.fillRect(0, 0, width, height)
            // Un cadre jaune glisse de case en case et montre ce qui sera modifié.
            val end = ring ?: return
            val start = ringFrom ?: end
            val part = slide.value
            fun at(a: Double, b: Double) = a + (b - a) * part
            val g = graphics.smooth()
            g.color = Color(CLOSE_COLOR)
            g.stroke = BasicStroke(3f)
            g.draw(RoundRectangle2D.Double(at(start.x, end.x) + 1.5, at(start.y, end.y) + 1.5, at(start.width, end.width) - 3, at(start.height, end.height) - 3, 9.0, 9.0))
            g.dispose()
        }
    }
    private val window = JWindow().apply {
        isAlwaysOnTop = true
        focusableWindowState = false
        background = Color(0, 0, 0, 0)
        contentPane = canvas
    }
    val active get() = window.isVisible
    private var lostSince = 0L
    private val follow = Timer(40) {
        // Une lecture ratée un instant n'annule pas le choix.
        if (place()) lostSince = 0 else if (lostSince == 0L) lostSince = System.nanoTime() else if (System.nanoTime() - lostSince > 1_500_000_000) { stop(); onPick(null) }
        aim()
    }

    private fun aim() {
        val slot = MouseInfo.getPointerInfo()?.location?.takeIf(window.bounds::contains)?.let(::under)
        val area = current()?.first
        val next = if (slot == null || area == null) null else Rectangle2D.Double(area.bounds.x + slot.box.x / area.scale - window.x, area.bounds.y + slot.box.y / area.scale - window.y, slot.box.width / area.scale, slot.box.height / area.scale)
        if (next == ring) return
        ringFrom = ring; ring = next
        slide.go(0.0, false); slide.go(1.0)
    }

    init {
        canvas.cursor = Cursor.getPredefinedCursor(Cursor.CROSSHAIR_CURSOR)
        canvas.addMouseListener(object : MouseAdapter() {
            override fun mousePressed(event: MouseEvent) {
                val slot = under(event.locationOnScreen)
                if (slot == null && event.button == MouseEvent.BUTTON1) return // à côté d'un pet : on attend encore
                stop()
                onPick(slot.takeIf { event.button == MouseEvent.BUTTON1 })
            }
        })
    }

    /** Faux si ni sac ni trade n'est ouvert. */
    fun start(): Boolean {
        if (!place()) return false
        window.isVisible = true
        follow.start()
        return true
    }

    fun stop() { follow.stop(); ring = null; ringFrom = null; window.isVisible = false }

    private fun place(): Boolean {
        val (area, reading) = current() ?: return false
        val zone = reading.grid?.zone ?: reading.area
        val bounds = Rectangle(area.bounds.x + (zone.x / area.scale).toInt(), area.bounds.y + (zone.y / area.scale).toInt(),
            (zone.width / area.scale).roundToInt(), (zone.height / area.scale).roundToInt())
        if (window.bounds != bounds) window.bounds = bounds
        return true
    }

    private fun under(point: Point): SlotValue? {
        val (area, reading) = current() ?: return null
        return slotAt(area, reading, point)
    }
}

/** La case sous ce point de l'écran. */
fun slotAt(area: ScreenArea, reading: Reading, point: Point): SlotValue? {
    val x = ((point.x - area.bounds.x) * area.scale).toInt()
    val y = ((point.y - area.bounds.y) * area.scale).toInt()
    val zone = reading.grid?.zone
    if (zone != null && y !in zone.y until zone.bottom) return null
    return reading.labels.firstOrNull { x in it.box.x until it.box.right && y in it.box.y until it.box.bottom }
}

/** Ce que le joueur a choisi. [pet] est null pour un pet absent de la liste ; [shark] est null s'il garde la value du site. */
class Correction(val pet: PetEntry?, val shark: Double?, val name: String)

/** Lit « 1 234,5 » comme « 1234.5 ». Null si ce n'est pas une value. */
fun readAmount(text: String): Double? =
    text.filterNot { it.isWhitespace() || it == '\u00A0' || it == '\u202F' }.replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() && it in 0.0..1e7 }

/** Petite fenêtre pour corriger un pet : son image, son nom, sa value. */
object EditWindow {
    private var frame: JFrame? = null

    /** [near] : la case choisie, à l'écran. La fenêtre s'ouvre juste à côté et prend aussitôt le clavier. */
    fun open(slot: SlotValue, image: Image, database: PetDatabase, system: ValueSystem, near: Rectangle, onReset: () -> Unit, onSave: (Correction) -> Unit): JFrame {
        frame?.dispose()
        return JFrame("Values Adopt Me - correction").apply {
            frame = this
            isUndecorated = true
            isAlwaysOnTop = true
            background = Color(0, 0, 0, 0)
            defaultCloseOperation = JFrame.DISPOSE_ON_CLOSE
            lateinit var stage: PopStage
            val close = { stage.close { dispose() } }
            val panel = content(slot, image, database, system, onReset, onSave, close)
            val size = panel.preferredSize
            val screen = GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices.map { it.defaultConfiguration.bounds }
                .let { all -> all.firstOrNull { it.contains(near.x, near.y) } ?: all.first() }
            // À droite de la case s'il y a la place, sinon à gauche.
            val right = near.x + near.width + 10 + size.width <= screen.x + screen.width
            val place = keepOnScreen(Rectangle(if (right) near.x + near.width + 10 else near.x - 10 - size.width, near.y + near.height / 2 - size.height / 2, size.width, size.height), listOf(screen))
            stage = PopStage(panel, if (right) 0.0 else size.width.toDouble(), (near.centerY - place.y).coerceIn(0.0, size.height.toDouble()))
            contentPane = stage
            pack()
            location = place
            rootPane.registerKeyboardAction({ close() }, KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW)
            val drag = object : MouseAdapter() {
                private var grip = Point()
                override fun mousePressed(e: MouseEvent) { grip = e.point }
                override fun mouseDragged(e: MouseEvent) = setLocation(e.xOnScreen - grip.x, e.yOnScreen - grip.y)
            }
            panel.addMouseListener(drag); panel.addMouseMotionListener(drag)
            isVisible = true
            bringToFront(this)
            stage.open { bringToFront(this); fields(panel).firstOrNull { it.name == if (slot.pet == null) "nom" else "value" }?.apply { requestFocusInWindow(); selectAll() } }
        }
    }

    private fun fields(panel: JPanel) = panel.components.filterIsInstance<JTextField>()

    fun content(slot: SlotValue, image: Image, database: PetDatabase, system: ValueSystem,
                onReset: () -> Unit, onSave: (Correction) -> Unit, close: () -> Unit): JPanel {
        val badges = slot.badges ?: Badges()
        fun field(text: String, size: Float) = JTextField(text).apply {
            font = toyFont(size)
            background = Color.WHITE; foreground = Toy.Ink; caretColor = Toy.Ink
            border = BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(Toy.Frame, 3, true), BorderFactory.createEmptyBorder(1, 9, 1, 9))
        }
        fun valueOf(pet: PetEntry?) = pet?.valueOf(system, badges.growth, badges.fly, badges.ride)
        val name = field(slot.pet.orEmpty(), 15f).apply { this.name = "nom" }
        val value = field(slot.value?.let(::formatAmount).orEmpty(), 26f).apply { this.name = "value" }
        var pet = database.pets.firstOrNull { it.id == slot.id }
        val start = pet
        fun showPet() {
            val typed = database.named(name.text)
            if (typed != null && typed.id != pet?.id) { pet = typed; value.text = valueOf(typed)?.let(::formatAmount).orEmpty() }
            if (typed == null && pet?.name != name.text.trim()) pet = null
            name.foreground = Toy.Ink
        }
        suggestions(name, database, ::showPet)

        val panel = object : JPanel(null) {
            override fun paintComponent(graphics: Graphics) {
                val g = graphics.smooth()
                g.round(0.0, 0.0, width.toDouble(), height.toDouble(), 34.0, Color.WHITE)
                g.round(4.0, 4.0, width - 8.0, height - 8.0, 27.0, Toy.Sky)
                g.cell(16.0, 16.0, 112.0, 112.0, 24.0)
                g.picture(image, 22.0, 22.0, 100.0)
                (if (system == ValueSystem.SHARK) Icon.SHARK else Icon.FROST).paint(g, 144.0, 77.0, 26.0, Toy.Frame)
                drawLetters(g, badges, 20.0, 138.0)
                g.dispose()
            }
        }.apply { isOpaque = false; preferredSize = Dimension(400, 184) }
        fun place(component: JComponent, x: Int, y: Int, w: Int, h: Int) { component.setBounds(x, y, w, h); panel.add(component) }
        val save = IconButton(Icon.CHECK, "Enregistrer") {
            val amount = readAmount(value.text)
            when {
                amount == null -> { value.background = Color(0xFFC9CF); value.requestFocusInWindow() }
                // Un nom inconnu serait ambigu : on le montre au lieu de l'enregistrer.
                pet == null && name.text.isNotBlank() && start != null -> { name.foreground = Toy.Red.face; name.requestFocusInWindow() }
                else -> {
                    val same = valueOf(pet)?.let { formatAmount(it) == formatAmount(amount) } == true
                    val shark = if (system == ValueSystem.FROST) amount * SHARK_PER_FROST else amount
                    onSave(Correction(pet, shark.takeIf { !same }, name.text.trim()))
                    close()
                }
            }
        }.apply { on = true }
        place(name, 144, 16, 240, 40)
        place(value, 178, 66, 206, 48)
        place(IconButton(Icon.CLOSE, "Annuler", close).apply { off = Toy.Red }, 212, 130, 52, 38)
        place(IconButton(Icon.UNDO, "Remettre la value du site") { onReset(); close() }.apply { off = Toy.Blue }, 272, 130, 52, 38)
        place(save, 332, 130, 52, 38)
        value.addActionListener { save.doClick(0) } // Entrée
        return panel
    }

    /** Petite liste de noms sous le champ, pendant la frappe. */
    private fun suggestions(field: JTextField, database: PetDatabase?, changed: () -> Unit) {
        val menu = JPopupMenu().apply { isFocusable = false }
        var choosing = false
        fun update() {
            changed()
            menu.isVisible = false
            if (choosing || !field.isShowing || database?.named(field.text) != null) return
            val found = database?.suggest(field.text).orEmpty()
            if (found.isEmpty()) return
            menu.removeAll()
            found.forEach { pet ->
                menu.add(JMenuItem(pet.name).apply {
                    font = field.font
                    addActionListener { choosing = true; field.text = pet.name; choosing = false }
                })
            }
            menu.show(field, 0, field.height)
        }
        field.document.addDocumentListener(object : DocumentListener {
            override fun insertUpdate(e: DocumentEvent) = update()
            override fun removeUpdate(e: DocumentEvent) = update()
            override fun changedUpdate(e: DocumentEvent) = Unit
        })
        // Entrée choisit la première proposition.
        field.addActionListener { database?.suggest(field.text, 1)?.firstOrNull()?.let { choosing = true; field.text = it.name; choosing = false } }
    }

}

fun crop(frame: Frame, box: Box) = BufferedImage(box.width, box.height, BufferedImage.TYPE_INT_RGB).apply {
    for (y in 0 until box.height) for (x in 0 until box.width) {
        val sx = (box.x + x).coerceIn(0, frame.width - 1)
        val sy = (box.y + y).coerceIn(0, frame.height - 1)
        setRGB(x, y, frame.pixels[sy * frame.width + sx])
    }
}


package fr.shadeleo.petvalues

import java.awt.Color
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import javax.imageio.ImageIO
import kotlin.test.*

/** Le trade tel qu'un téléphone ou une tablette le montre : presque tout l'écran, à toutes les tailles. */
class PhoneTradeTest {
    private val screens = listOf("Galaxy" to (2340 to 1080), "20:9" to (2400 to 1080), "16:9" to (1280 to 720), "Pixel" to (2992 to 1344), "tablette" to (2560 to 1600), "4:3" to (2048 to 1536))

    /** [fill] : part de la hauteur prise par la capture. L'image est lue à 720 points de haut, comme sur Android. */
    private fun scene(name: String, screen: Pair<Int, Int>, fill: Double): Frame {
        val source = ImageIO.read(javaClass.getResource("/$name.png"))
        val h = 720; val w = screen.first * 720 / screen.second
        val scale = minOf(h * fill / source.height, w.toDouble() / source.width)
        val image = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        image.createGraphics().apply {
            color = Color(90, 140, 190); fillRect(0, 0, w, h)
            setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
            val iw = (source.width * scale).toInt(); val ih = (source.height * scale).toInt()
            drawImage(source, (w - iw) / 2, (h - ih) / 2, iw, ih, null); dispose()
        }
        return Frame(w, h, image.getRGB(0, 0, w, h, null, 0, w))
    }

    @Test fun toutesLesTailles() {
        val expected = mapOf("trade" to (12 to 1), "trade-gris" to (1 to 0), "trade-accepte" to (1 to 1), "trade-bulles" to (1 to 1), "trade-reflet" to (0 to 0))
        val wrong = java.util.concurrent.ConcurrentLinkedQueue<String>()
        screens.parallelStream().forEach { (device, size) -> for ((name, count) in expected) for (fill in listOf(1.0, 0.9, 0.8, 0.7, 0.6, 0.5, 0.4)) {
            val trade = detectTrade(scene(name, size, fill))
            val got = trade?.let { it.left.count { s -> !s.hidden } to it.right.count { s -> !s.hidden } }
            if (got != count) wrong += "$device $name $fill : $got au lieu de $count ${trade?.right}"
        } }
        println(wrong.joinToString("\n")); assertEquals(0, wrong.size)
    }

    private val pets by lazy {
        val image = ImageIO.read(javaClass.getResource("/trade.png"))
        val trade = detectTrade(Frame(image.width, image.height, image.getRGB(0, 0, image.width, image.height, null, 0, image.width)))!!
        (trade.left + trade.right).map { image.getSubimage(it.box.x + 1, it.box.y + 1, it.box.width - 2, it.box.height - 2) }
    }
    private class Look(val line: Int, val empty: Int, val back: Int)
    private val looks = listOf(Look(0x333333, 0x949A92, 0xB3B3B3), Look(0x2AA9E0, 0x90D3EE, 0xB2F0FF), Look(0xE86AA8, 0xF7B6D6, 0xFFDDEE), Look(0x7A4FD0, 0xB9A2EA, 0xDDD0FA))

    /** Trade de téléphone aux mesures relevées en jeu : fenêtre de 58 % sur 74 %, grilles de 21 % de la largeur. */
    private fun phone(screen: Pair<Int, Int>, look: Look, left: Int, right: Int, plus: Boolean = true, tick: Boolean = false, scroll: Double = 0.0, share: Double = 0.21, between: Double = 0.12): Pair<Frame, List<List<Box>>> {
        val h = 720; val w = screen.first * 720 / screen.second
        val image = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        val g = image.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.color = Color(90, 140, 190); g.fillRect(0, 0, w, h)
        val side = (minOf(w * share, h * 0.46)).toInt(); val gap = (w * between).toInt()
        val x0 = (w - 2 * side - gap) / 2; val y0 = h * 23 / 100
        g.color = Color(look.back); g.fillRoundRect(x0 - side / 12, y0 - side / 4, 2 * side + gap + side / 6, side * 3 / 2, 16, 16)
        val places = listOf(x0 to left, x0 + side + gap to right).mapIndexed { index, (x, count) ->
            g.color = Color(look.line); g.fillRoundRect(x, y0, side, side, 10, 10)
            val columns = if (count <= 3) 2 else 3
            val bar = if (count > 9) side * 5 / 100 else 0
            val line = side * 24 / 1000.0
            val size = (side - bar - (columns + 1) * line) / columns
            val clip = g.clip; g.clipRect(x, (y0 + line / 2).toInt(), side, (side - line).toInt())
            val rows = if (count > 9) (count + 2) / 3 else columns
            val boxes = (0 until rows * columns).map { i ->
                val bx = (x + line + i % columns * (size + line)).toInt(); val by = (y0 + line + i / columns * (size + line) - (if (count > 9) scroll else 0.0) * size).toInt()
                val shown = if (index == 0 && plus) count else count
                g.color = Color(look.empty); g.fillRoundRect(bx, by, size.toInt(), size.toInt(), 8, 8)
                if (i < shown) { g.color = Color(0xF7FFF5); g.fillRoundRect(bx, by, size.toInt(), size.toInt(), 8, 8); g.drawImage(pets[i % pets.size], bx + 2, by + 2, size.toInt() - 4, size.toInt() - 4, null) }
                else if (i == shown && index == 0 && plus) { g.color = Color(0x4CC853); g.fillRoundRect(bx, by, size.toInt(), size.toInt(), 8, 8); g.color = Color.WHITE; g.fillRect(bx + size.toInt() / 4, by + size.toInt() * 45 / 100, size.toInt() / 2, size.toInt() / 10) }
                Box(bx, by, size.toInt(), size.toInt())
            }.take(count)
            g.clip = clip
            if (bar > 0) { g.color = Color(0xEEEEEE); g.fillRoundRect(x + side - bar, y0 + 6, bar - 4, side / 2, 4, 4) }
            boxes
        }
        if (tick) { g.color = Color(0x2DB92D); g.stroke = java.awt.BasicStroke(side / 12f); val x = x0 + side + gap; g.drawPolyline(intArrayOf(x + side / 8, x + side / 3, x + side * 9 / 10), intArrayOf(y0 + side / 2, y0 + side * 9 / 10, y0 + side / 10), 3) }
        g.dispose()
        return Frame(w, h, image.getRGB(0, 0, w, h, null, 0, w)) to places
    }

    @Test fun deuxColonnesSurTelephone() {
        pets
        val wrong = java.util.concurrent.ConcurrentLinkedQueue<String>()
        screens.parallelStream().forEach { (device, size) -> for (left in listOf(0, 1, 2, 3, 4, 6, 9)) for (right in listOf(0, 1, 2, 3, 5, 9)) for (tick in listOf(false, true)) for ((share, between) in listOf(0.21 to 0.12, 0.16 to 0.16)) {
            // Chaque couleur du jeu passe à son tour, avec chaque forme de trade.
            val n = (left + right + size.first / 10 + (share * 100).toInt() + (if (tick) 1 else 0)) % looks.size; val look = looks[n]
            val (frame, places) = phone(size, look, left, right, tick = tick, share = share, between = between)
            val trade = detectTrade(frame)
            val got = trade?.let { listOf(it.left, it.right).map { side -> side.filter { s -> !s.hidden } } }
            val good = got != null && got.zip(places).all { (slots, boxes) -> slots.size == boxes.size && slots.zip(boxes).all { (s, b) -> kotlin.math.abs(s.box.x - b.x) <= 3 && kotlin.math.abs(s.box.y - b.y) <= 3 && kotlin.math.abs(s.box.width - b.width) <= 4 } }
            if (!good) wrong += "$device look$n $left/$right coche=$tick $share : ${got?.map { it.size }} ${trade?.right?.map { "${it.box.x},${it.box.y},${it.box.width} ${it.covered} ${it.hidden}" }} ${got?.firstOrNull()?.firstOrNull()?.box} ${places[0].firstOrNull()}"
        } }
        println(wrong.take(40).joinToString("\n") { "FAUX $it" }); assertEquals(0, wrong.size)
    }

    /** Plus de neuf pets : la grille défile. Ceux qu'on ne voit pas en entier ne doivent jamais donner un total sûr. */
    @Test fun grilleQuiDefile() {
        val wrong = mutableListOf<String>()
        for ((device, size) in screens) for ((n, look) in looks.withIndex()) for (scroll in listOf(0.0, 0.3, 0.5, 0.7)) {
            val (frame, places) = phone(size, look, 12, 2, scroll = scroll)
            val trade = detectTrade(frame)
            val whole = trade?.left.orEmpty().filter { !it.covered }
            val right = whole.all { s -> places[0].any { b -> kotlin.math.abs(s.box.x - b.x) <= 3 && kotlin.math.abs(s.box.y - b.y) <= 3 } }
            if (trade == null || whole.size < 6 || !right || trade.left.none { it.covered } || trade.right.size != 2) wrong += "$device look$n $scroll : ${trade?.left?.map { "${it.box.x},${it.box.y},${it.covered}" }} / ${trade?.right?.size} ${places[0].map { "${it.x},${it.y}" }}"
        }
        println(wrong.take(12).joinToString("\n") { "DEFILE $it" }); assertEquals(0, wrong.size)
    }
}

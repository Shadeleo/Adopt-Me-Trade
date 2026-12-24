package fr.shadeleo.petvalues

import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Image RGB indépendante de Windows et d'Android (pixels au format 0xAARRGGBB). */
class Frame(val width: Int, val height: Int, val pixels: IntArray) {
    init { require(pixels.size == width * height) }

    /** Un pixel sur deux, pour chercher vite sur un grand écran. */
    fun halved(): Frame {
        val w = width / 2
        return Frame(w, height / 2, IntArray(w * (height / 2)) { pixels[it / w * 2 * width + it % w * 2] })
    }
}

data class Box(val x: Int, val y: Int, val width: Int, val height: Int) {
    val right get() = x + width
    val bottom get() = y + height
    val centerX get() = x + width / 2
    val centerY get() = y + height / 2
    fun moved(dx: Int, dy: Int) = Box(x + dx, y + dy, width, height)
    fun contains(other: Box) = other.centerX in x until right && other.centerY in y until bottom
}

@Serializable
data class Badges(val growth: Growth = Growth.NORMAL, val fly: Boolean = false, val ride: Boolean = false)

/**
 * [badges] est null si les pastilles sont trop floues pour être lues sans risque. [covered] : une fiche du jeu
 * passe devant ; [hidden] : au point qu'on ne voit plus s'il y a un pet.
 */
data class Slot(val box: Box, val badges: Badges?, val covered: Boolean = false, val hidden: Boolean = false)

sealed interface GameScreen {
    /** Zone occupée par le trade ou l'inventaire. */
    val area: Box
    /** [clear] : rien ne passe devant, pas même devant une case vide. */
    data class Trade(val left: List<Slot>, val right: List<Slot>, override val area: Box, val clear: Boolean = true) : GameScreen
    data class Inventory(val slots: List<Slot>, val petsTab: Boolean, override val area: Box, val grid: Grid? = null,
        /** Catégories d'objets de l'onglet ouvert, null si tout est possible. */
        val types: Set<String>? = null) : GameScreen
}

internal val Int.r get() = this shr 16 and 255
internal val Int.g get() = this shr 8 and 255
internal val Int.b get() = this and 255

/** Renvoie null si ni un trade ni un inventaire ne sont visibles. */
fun detectScreen(frame: Frame): GameScreen? {
    val regions = flatRegions(frame)
    val orange = components(frame) { isOrange(it) }.map { it.first }
    val green = lazy(LazyThreadSafetyMode.NONE) { components(frame) { isGreen(it) }.map { it.first } }
    // Le sac d'abord : pendant un trade, il s'ouvre par-dessus.
    return detectBackpack(frame, regions, orange, green) ?: detectTrade(frame, regions) ?: detectOldBackpack(frame, orange, green)
}

/** Seulement le trade, même si le sac est ouvert à côté. */
fun detectTrade(frame: Frame): GameScreen.Trade? = detectTrade(frame, flatRegions(frame))

/**
 * Un trade : deux grilles jumelles, côte à côte. Sur PC, trois colonnes. Sur téléphone, chaque côté a deux colonnes
 * de grandes cases tant qu'il porte peu de pets, puis trois. Les couleurs ne servent pas, car elles changent (bleu, gris...).
 */
private fun detectTrade(frame: Frame, regions: List<Region>): GameScreen.Trade? {
    val grids = regions.filter {
        it.box.width >= 100 && it.box.width.toDouble() / it.box.height in 0.5..1.7 &&
            it.count.toDouble() / (it.box.width * it.box.height) in 0.03..0.4 // seulement les traits de la grille
    }.map { Region(trimTop(frame, it), it.count, it.color) }
    for (left in grids) for (right in grids) {
        val width = left.box.width
        // Sur l'écran de confirmation, les grilles sont plus petites et plus écartées.
        if (right.box.x - left.box.right !in 1..width * 3 / 2) continue
        if (abs(width - right.box.width) > width * 0.05 || abs(left.box.y - right.box.y) > width * 0.05) continue
        // Une bulle peut cacher le bas d'une des grilles : elles ont la même hauteur.
        val height = max(left.box.height, right.box.height)
        val a = Side.of(frame, left, height); val b = Side.of(frame, right, height)
        // Un côté tout caché : ses colonnes se lisent sur les traits, sinon il prend la forme de l'autre.
        if (a == null && b == null) continue
        val mine = a ?: Side.lines(frame, left, height, b!!) ?: b!!.beside(left.box)
        val theirs = b ?: Side.lines(frame, right, height, a!!) ?: a!!.beside(right.box)
        val clear = listOf(left to mine, right to theirs).all { (panel, side) -> side.clear(frame, panel) }
        return GameScreen.Trade(mine.cells(frame, left), theirs.cells(frame, right), around(listOf(left.box, right.box)), clear)
    }
    return null
}

/** Les cases d'un côté du trade : [columns] colonnes, première case en [x], [y]. [top] et [bottom] : bords de la grille. */
private class Side(val columns: Int, val size: Int, val gap: Double, val x: Double, val y: Double, val top: Int, val bottom: Int, val bar: Boolean = false) {
    private val pitch = size + gap
    fun beside(box: Box) = Side(columns, size, gap, box.x + gap, box.y + gap, box.y, box.y + bottom - top)

    // Toutes les cases sont lues par calcul : même cachée par la coche verte, aucune n'est oubliée.
    private fun boxes(frame: Frame): List<Box> {
        val rows = if (abs(y - top - gap) < 2) ((bottom - top - gap) / pitch).let { full ->
            // Une rangée coupée en bas : la grille défile, il reste des pets à voir.
            if (bar && full - full.toInt() > 0.06) full.toInt() + 1 else full.roundToInt()
        } else ((bottom - y - size * 0.2) / pitch).toInt() + 1
        return (0 until rows * columns).map { i -> Box((x + i % columns * pitch).roundToInt(), (y + i / columns * pitch).roundToInt(), size, size) }
            .filter { it.bottom <= frame.height && it.right <= frame.width && it.y >= 0 }
    }

    /** Case coupée par le bord d'une grille qui défile. */
    private fun cut(box: Box) = box.y < top || box.bottom > bottom + gap

    fun clear(frame: Frame, panel: Region): Boolean {
        val whole = boxes(frame).filter { !cut(it) }.take(columns * columns)
        // La cloche du jeu et sa pastille mordent souvent sur le bas de la grille : ce trait-là ne compte pas.
        return whole.withIndex().none { (i, box) -> covered(frame, box, gap, panel.color, tick = false, foot = i < columns * (columns - 1)) }
    }

    fun cells(frame: Frame, panel: Region): List<Slot> {
        val slots = mutableListOf<Slot>()
        for (box in boxes(frame)) {
            val above = box.y < top
            if (!above && (emptyTop(frame, box) || emptyUnderTick(frame, box))) break // les pets se rangent dans l'ordre : rien après une case vide
            // À moitié visible, un pet pourrait être confondu : il compte comme caché, et le total reste incomplet.
            if (cut(box)) { slots += Slot(box, null, covered = true, hidden = false); continue }
            val covered = covered(frame, box, gap, panel.color)
            val visible = hasPet(frame, box)
            if (!visible && !covered) continue
            // Sous une grille plus courte que l'autre, il n'y a pas de case : juste le fond de la fenêtre.
            if (!visible && box.y + box.height / 2 > panel.box.bottom && flat(frame, box)) continue
            slots += Slot(box, null, covered, hidden = !visible)
        }
        return withBadges(frame, slots)
    }

    companion object {
        /** Compte les colonnes d'après les traits entre elles, là où la coche verte ne passe pas. */
        fun lines(frame: Frame, panel: Region, height: Int, other: Side): Side? {
            val box = panel.box
            fun line(x: Int): Double {
                val seen = (box.y until min(frame.height, box.bottom) step 2).map { frame.pixels[it * frame.width + x] }.filter { !isGreen(it) }
                return if (seen.isEmpty()) 0.0 else seen.count { close(it, panel.color) } / seen.size.toDouble()
            }
            val two = line(box.centerX); val three = min(line(box.x + (box.width + other.gap / 2).toInt() / 3), line(box.right - (box.width + other.gap / 2).toInt() / 3))
            val columns = if (two > 0.7 && two > three) 2 else if (three > 0.7) 3 else return null
            val size = ((box.width - (columns + 1) * other.gap) / columns).roundToInt()
            return Side(columns, size, other.gap, box.x + other.gap, box.y + other.gap, box.y, box.y + height)
        }

        fun of(frame: Frame, panel: Region, height: Int): Side? {
            val box = panel.box
            val found = squares(frame, box, panel.color).filter { box.width / it.width.toDouble() in 2.0..4.2 }
            if (found.isEmpty()) return null
            val size = found.map { it.width }.sorted()[found.size / 2]
            val whole = found.filter { abs(it.width - size) <= max(2, size / 25) }
            val ratio = box.width / size.toDouble()
            // Entre les deux, ce n'est pas une grille de trade. Au-delà de 3,7, une barre de défilement prend la place à droite.
            val columns = if (ratio < 2.6) 2 else if (ratio >= 3.0) 3 else return null
            var gap = (box.width - columns * size) / (columns + 1.0)
            val margin = whole.minOf { it.x } - box.x
            val steps = whole.map { it.x }.distinct().sorted().zipWithNext { a, b -> b - a - size }.filter { it in 1..size / 3 }.sorted()
            val step = steps.getOrNull(steps.size / 2) ?: gap.roundToInt()
            val bar = columns == 3 && margin <= step * 2 && box.width - margin - 3 * size - 2 * step > step * 1.6 + 3
            if (bar) gap = step.toDouble()
            val top = box.y + gap
            // La grille a défilé si aucune rangée n'est à sa place.
            val pitch = size + gap
            val shifts = whole.map { (it.y - top).mod(pitch) }.sorted()
            val shift = shifts[shifts.size / 2]
            val scrolled = bar && shift > size * 0.05 && shift < pitch - size * 0.05
            return Side(columns, size, gap, box.x + if (bar) margin.toDouble() else gap,
                if (scrolled) top + shift - (if (shift > size * 0.2) pitch else 0.0) else top, box.y, box.y + height, bar)
        }
    }
}

/** Le bas d'une lettre du pseudo (g, j, p...) peut toucher le cadre : on part du premier trait complet. */
private fun trimTop(frame: Frame, region: Region): Box {
    val box = region.box
    for (y in box.y until box.y + box.height / 4) {
        val count = (box.x until box.right).count { close(frame.pixels[y * frame.width + it], region.color) }
        if (count > box.width * 0.6) return Box(box.x, y, box.width, box.bottom - y)
    }
    return box
}

private fun flat(frame: Frame, box: Box): Boolean {
    val pixels = frame.scaled(box, 12)
    return pixels.count { close(it, pixels[78]) } >= pixels.size * 0.9
}

/** Case grise dont le haut est visible et uni, même si une fiche en cache le reste. Un pet a un fond clair. */
private fun emptyTop(frame: Frame, box: Box): Boolean {
    val ys = box.y + box.height / 12..box.y + box.height / 5
    val xs = box.x + box.width / 6..box.right - box.width / 6
    // La grande coche verte « accepté » peut passer dessus : on juge sur le reste.
    val seen = ys.flatMap { y -> xs.map { x -> frame.pixels[y * frame.width + x] } }.filter { !isGreen(it) }
    if (seen.size * 3 < ys.count() * xs.count()) return false
    val first = seen[0]
    if (min(first.r, min(first.g, first.b)) >= 212 || max(first.r, max(first.g, first.b)) - min(first.r, min(first.g, first.b)) > 40) return false
    val others = seen.count { !close(it, first) }
    return if (seen.size == ys.count() * xs.count()) others == 0 else others * 5 <= seen.size
}

/** Case vide sous la grande coche verte : hors du vert, une seule couleur, et pas le fond clair d'un pet. */
private fun emptyUnderTick(frame: Frame, box: Box): Boolean {
    val inside = Box(box.x + box.width / 12, box.y + box.height / 12, box.width * 5 / 6, box.height * 5 / 6)
    if (inside.bottom > frame.height || inside.right > frame.width) return false
    val pixels = frame.scaled(inside, 24)
    val rest = pixels.filter { !isGreen(it) }
    if (rest.size > pixels.size * 0.95 || rest.size < pixels.size * 0.25) return false
    val color = rest.sortedBy { it.g }[rest.size / 2]
    if (min(color.r, min(color.g, color.b)) >= 212) return false
    return rest.count { close(it, color) } >= rest.size * 0.8
}

/** Vrai si une fiche ou une bulle passe sur le cadre de la case : un badge pourrait être caché. Sans [tick], la coche verte « accepté » ne compte pas. */
private fun covered(frame: Frame, box: Box, gap: Double, color: Int, tick: Boolean = true, foot: Boolean = true): Boolean {
    val half = max(1, (gap / 2).roundToInt())
    fun hidden(x: Int, y: Int) = x in 0 until frame.width && y in 0 until frame.height &&
        frame.pixels[y * frame.width + x].let { !close(it, color) && (tick || !isGreen(it)) }
    val steps = 1..9
    val sides = listOf(
        steps.count { hidden(box.x - half, box.y + it * box.height / 10) }, steps.count { hidden(box.right + half - 1, box.y + it * box.height / 10) },
        if (foot) steps.count { hidden(box.x + it * box.width / 10, box.bottom + half - 1) } else 0,
    )
    return sides.any { it >= 2 }
}

internal fun isGreen(color: Int) = color.g > 130 && color.g - color.r > 50 && color.g - color.b > 50
internal fun isOrange(color: Int) = color.r > 215 && color.g in 90..175 && color.b < 90

/** Ce que contient chaque onglet du sac, ligne par ligne. Le premier et le dernier mélangent tout. */
private val TABS = listOf(
    null, setOf(PETS, "eggs"),
    setOf("pet wear"), setOf("strollers"),
    setOf("food", "other"), setOf("vehicles"),
    setOf("toys", "other"), setOf("gifts", "eggs", "other"),
    setOf("stickers"), null,
)

internal fun tabTypes(index: Int): Set<String>? = TABS.getOrNull(index)

/** Le sac actuel : catégories en icônes sur deux colonnes, la deuxième étant « Pets ». */
private fun detectBackpack(frame: Frame, regions: List<Region>, orange: List<Box>, green: Lazy<List<Box>>): GameScreen.Inventory? {
    fun buttons(all: List<Box>) = all.filter { it.width >= 24 && it.width.toDouble() / it.height in 1.1..2.2 }
    // Le bouton orange est celui de l'onglet ouvert : sans lui, inutile de chercher plus loin.
    for (active in buttons(orange)) {
        val tabs = buttons(green.value).filter {
            abs(it.width - active.width) <= active.width * 0.12 &&
                abs(it.x - active.x) < active.width * 1.4 && abs(it.y - active.y) < active.width * 5
        } + active
        val left = tabs.minOf { it.x }
        val columns = tabs.groupBy { (it.x - left + active.width / 2) / active.width }
        if (tabs.size < 6 || columns.keys != setOf(0, 1)) continue
        val tabArea = around(tabs)
        // Le fond gris du trade peut dépasser derrière le sac : le bon fond est le plus petit qui porte des cases.
        fun beside(panel: Region) = squares(frame, Box(tabArea.right, tabArea.y - active.height, panel.box.right - tabArea.right, panel.box.bottom - tabArea.y + active.height), panel.color)
            .filter { it.width in active.width..active.width * 2 }
        val panels = regions.filter { it.box.contains(tabArea) || it.box.x <= tabArea.x && it.box.right > tabArea.right }
            .filter { it.box.x <= tabArea.x && it.box.y <= tabArea.y && it.box.bottom >= tabArea.centerY && it.box.width > tabArea.width * 2.5 && it.box.width < tabArea.width * 6 }
            .sortedBy { it.box.width * it.box.height }
        // Du même gris, le trade et le sac peuvent se coller en un seul fond trop large : on y découpe la place du sac.
        val glued = regions.filter { it.box.contains(tabArea) && it.box.width >= tabArea.width * 6 }.map {
            val x = tabArea.x - tabArea.width / 10; val y = max(it.box.y, tabArea.y - tabArea.width * 6 / 10)
            Region(Box(x, y, min(it.box.right, tabArea.x + tabArea.width * 4) - x, it.box.bottom - y), it.count, it.color)
        }
        val panel = panels.firstOrNull { beside(it).isNotEmpty() } ?: glued.firstOrNull { beside(it).size >= 4 } ?: panels.firstOrNull() ?: continue
        val squares = beside(panel)
        val petsTab = active.x > left + active.width / 2 && active.y < tabs.minOf { it.y } + active.height / 2
        val row = ((active.y - tabs.minOf { it.y }) / (active.width * 0.786)).roundToInt()
        val index = row * 2 + if (active.x > left + active.width / 2) 1 else 0
        val types = tabTypes(index)
        val objects = types != null && PETS !in types
        val cells = squares.filter { if (objects) hasThing(frame.scaled(it, 24)) else hasPet(frame, it) }
        // Le panneau blanc des catégories commence à la même hauteur que la grille.
        val top = tabArea.y - active.height * 62 / 100
        val scroll = Box(tabArea.right, top, panel.box.right - tabArea.right, panel.box.bottom - top)
        return GameScreen.Inventory(slots(frame, cells), petsTab, panel.box, gridOf(squares, scroll, tabArea, panel.color, active, index), types)
    }
    return null
}

private fun gridOf(squares: List<Box>, zone: Box, tabs: Box, background: Int, active: Box, index: Int): Grid? {
    if (squares.isEmpty()) return null
    val size = squares.map { it.width }.sorted()[squares.size / 2]
    val found = squares.map { it.x }.sorted().fold(listOf<Int>()) { xs, x -> if (xs.isEmpty() || x - xs.last() > size / 2) xs + x else xs }
    // Un seul objet dans l'onglet : l'écart entre deux cases se déduit de leur taille (160 pour 152 dans le jeu).
    val pitch = found.zipWithNext { a, b -> b - a }.minOrNull() ?: (size * 20 / 19)
    if (pitch > size * 1.3) return null
    // Une infobulle peut cacher une colonne : on complète avec l'écart régulier.
    val before = generateSequence(found.first() - pitch) { it - pitch }.takeWhile { it >= zone.x }.toList().reversed()
    val after = generateSequence(found.first()) { it + pitch }.takeWhile { it + size <= zone.right }.toList()
    return Grid(before + after, size, zone, tabs, background, active, index)
}

/** L'ancien sac, à fond bleu clair, avec les noms des catégories en colonne. */
private fun detectOldBackpack(frame: Frame, orange: List<Box>, green: Lazy<List<Box>>): GameScreen.Inventory? {
    fun tabs(all: List<Box>) = all.filter { it.width >= 50 && it.width.toDouble() / it.height in 2.5..6.5 }
    val names = tabs(orange).ifEmpty { return null }
    val greenTabs = tabs(green.value)
    val active = names.firstOrNull { one ->
        greenTabs.count { abs(it.x - one.x) < one.width / 5 && abs(it.width - one.width) < one.width / 4 } >= 2
    } ?: return null
    val tiles = components(frame) { min(it.r, min(it.g, it.b)) >= 212 }
        .filter { (box, count) -> isSquare(box) && count > box.width * box.height * 0.18 }.map { it.first }
    val column = greenTabs.filter { abs(it.x - active.x) < active.width / 5 }
    val slots = slots(frame, tiles.filter { it.x >= active.right })
    // Un panneau du jeu a aussi des lignes vertes et orange : il faut de vraies rangées de cases à côté.
    if (slots.groupBy { it.box.y }.count { it.value.size >= 3 } < 2) return null
    return GameScreen.Inventory(slots, column.none { it.bottom <= active.centerY }, around(column + active + slots.map { it.box }),
        types = if (column.none { it.bottom <= active.centerY }) setOf(PETS, "eggs") else null)
}

private fun isSquare(box: Box) = box.width >= 36 && box.width.toDouble() / box.height in 0.85..1.18

/** Cases carrées posées sur un fond uni de couleur [background], dans [zone]. */
private fun squares(frame: Frame, zone: Box, background: Int): List<Box> =
    components(frame, zone) { !close(it, background) }.map { it.first }.filter(::isSquare)

/**
 * Le bouton vert « + », même quand son reflet blanc passe dessus (toutes les deux ou trois secondes).
 * Il est vert jusqu'au bord ; un pet vert, lui, est posé sur un fond clair.
 */
internal fun isPlus(pixels: IntArray): Boolean {
    val ring = pixels.filterIndexed { i, _ -> val x = i % 24; val y = i / 24; minOf(x, y, 23 - x, 23 - y) == 2 }
    return ring.count(::isGreen) > ring.size * 0.65
}

/** Dans les onglets d'objets, chaque case en contient un, même presque blanc (bulle transparente) ou pas encore chargé. */
internal fun hasThing(pixels: IntArray) = !isPlus(pixels)

/** Faux pour une case vide, le bouton « + » ou « ... » : une seule couleur y domine. */
private fun hasPet(frame: Frame, box: Box) = hasPet(frame.scaled(box, 24))

internal fun hasPet(pixels: IntArray): Boolean {
    if (isPlus(pixels)) return false
    // Le centre seul : le bord d'une case vide peut avoir un liseré et un coin colorés.
    val center = pixels.filterIndexed { i, _ -> i % 24 in 5..18 && i / 24 in 5..18 }
    if (center.count { min(it.r, min(it.g, it.b)) >= 212 } > center.size * 0.95) return false
    val counts = pixels.filter { min(it.r, min(it.g, it.b)) < 212 }
        .groupingBy { (it.r / 24 shl 8) or (it.g / 24 shl 4) or (it.b / 24) }.eachCount()
    return (counts.values.maxOrNull() ?: 0) < pixels.size * 0.55
}

private fun around(boxes: List<Box>): Box {
    val x = boxes.minOf { it.x }
    val y = boxes.minOf { it.y }
    return Box(x, y, boxes.maxOf { it.right } - x, boxes.maxOf { it.bottom } - y)
}

private fun slots(frame: Frame, boxes: List<Box>): List<Slot> {
    if (boxes.isEmpty()) return emptyList()
    val size = boxes.map { it.width }.sorted()[boxes.size / 2]
    val rows = mutableListOf<MutableList<Box>>()
    boxes.filter { abs(it.width - size) <= size * 0.12 }.sortedBy { it.y }.forEach { box ->
        rows.lastOrNull()?.takeIf { abs(it[0].y - box.y) < size / 3 }?.add(box) ?: rows.add(mutableListOf(box))
    }
    return rows.flatMap { row ->
        val y = row.map { it.y }.sorted()[row.size / 2]
        row.sortedBy { it.x }.map { Box(it.x, y, min(size, frame.width - it.x), min(size, frame.height - y)) }
    }.let { all -> withBadges(frame, all.map { Slot(it, null) }) }
}

/** Lit les pastilles de toutes les cases en même temps, sauf celles qu'une fiche du jeu recouvre. L'ordre est gardé. */
private fun withBadges(frame: Frame, slots: List<Slot>): List<Slot> =
    slots.parallelStream().map { if (it.covered) it else it.copy(badges = readBadges(frame, it.box)) }.collect(java.util.stream.Collectors.toList())

/** Zones de pixels voisins qui vérifient [test], avec leur nombre de pixels. */
private inline fun components(frame: Frame, zone: Box = Box(0, 0, frame.width, frame.height), test: (Int) -> Boolean): List<Pair<Box, Int>> {
    val open = BooleanArray(frame.pixels.size)
    val left = max(0, zone.x); val right = min(frame.width, zone.right)
    val rows = max(0, zone.y) until min(frame.height, zone.bottom)
    for (y in rows) for (index in y * frame.width + left until y * frame.width + right) open[index] = test(frame.pixels[index])
    val flood = Flood(frame.width, frame.height)
    val result = mutableListOf<Pair<Box, Int>>()
    for (y in rows) for (start in y * frame.width + left until y * frame.width + right) if (open[start]) {
        flood.fill(start, { open[it] }) { open[it] = false }
        if (flood.count >= 200) result += flood.box to flood.count
    }
    return result
}

/**
 * Parcourt une zone de pixels voisins, trait par trait : bien plus rapide que pixel par pixel, ce qui compte sur un téléphone.
 * Le même objet sert pour toutes les zones d'une image.
 */
private class Flood(val width: Int, val height: Int) {
    var stack = IntArray(4096)
    var top = 0
    var count = 0
    private var x0 = 0; private var y0 = 0; private var x1 = 0; private var y1 = 0
    val box get() = Box(x0, y0, x1 - x0 + 1, y1 - y0 + 1)

    fun clear() { top = 0; count = 0; x0 = width; y0 = height; x1 = 0; y1 = 0 }
    fun push(index: Int) { if (top == stack.size) stack = stack.copyOf(top * 2); stack[top++] = index }
    fun line(from: Int, to: Int, y: Int) {
        count += to - from + 1
        if (from < x0) x0 = from
        if (to > x1) x1 = to
        if (y < y0) y0 = y
        if (y > y1) y1 = y
    }

    /** [open] : ce pixel fait partie de la zone et n'a pas encore été pris. [take] le prend. */
    inline fun fill(start: Int, open: (Int) -> Boolean, take: (Int) -> Unit) {
        clear()
        push(start)
        while (top > 0) {
            val index = stack[--top]
            if (!open(index)) continue
            val y = index / width
            val first = y * width; val last = first + width - 1
            var a = index; while (a > first && open(a - 1)) a--
            var b = index; while (b < last && open(b + 1)) b++
            for (i in a..b) take(i)
            line(a - first, b - first, y)
            // Au-dessus et au-dessous, un seul départ par trait.
            var side = -width
            while (side <= width) {
                if (y + (if (side < 0) -1 else 1) in 0 until height) {
                    var inside = false
                    for (i in a + side..b + side) { val now = open(i); if (now && !inside) push(i); inside = now }
                }
                side += 2 * width
            }
        }
    }
}

internal class Region(val box: Box, val count: Int, val color: Int)

internal fun close(a: Int, b: Int) = abs(a.r - b.r) <= 16 && abs(a.g - b.g) <= 16 && abs(a.b - b.b) <= 16

/** Zones de couleur unie. */
internal fun flatRegions(frame: Frame): List<Region> {
    val pixels = frame.pixels
    val done = BooleanArray(pixels.size)
    val flood = Flood(frame.width, frame.height)
    val result = mutableListOf<Region>()
    for (start in done.indices) {
        if (done[start]) continue
        val seed = pixels[start]
        val red = seed.r; val green = seed.g; val blue = seed.b
        var reds = 0L; var greens = 0L; var blues = 0L
        flood.fill(start, { !done[it] && pixels[it].let { c -> c == seed || abs(c.r - red) <= 16 && abs(c.g - green) <= 16 && abs(c.b - blue) <= 16 } }) {
            done[it] = true
            val c = pixels[it]
            reds += c.r; greens += c.g; blues += c.b
        }
        val count = flood.count
        if (count >= 200) result += Region(flood.box, count,
            // La moyenne, car le premier pixel est souvent sur un bord flou.
            ((reds / count).toInt() shl 16) or ((greens / count).toInt() shl 8) or (blues / count).toInt())
    }
    return result
}

/** Réduit une case à [size] x [size] pixels, en moyennant les couleurs. Ce qui dépasse de l'image est noir. */
internal fun Frame.scaled(box: Box, size: Int) = IntArray(size * size) { i ->
    val x0 = box.x + i % size * box.width / size
    val y0 = box.y + i / size * box.height / size
    val x1 = max(x0 + 1, box.x + (i % size + 1) * box.width / size)
    val y1 = max(y0 + 1, box.y + (i / size + 1) * box.height / size)
    var r = 0; var g = 0; var b = 0; var n = 0
    for (y in max(0, y0) until min(height, y1)) for (x in max(0, x0) until min(width, x1)) {
        pixels[y * width + x].let { r += it.r; g += it.g; b += it.b }
        n++
    }
    if (n == 0) 0 else (r / n shl 16) or (g / n shl 8) or (b / n)
}

private const val TILE = 72

/** Un rond où chercher une pastille : la place de ses points, ceux du centre, ceux du bord, et leur secteur sur huit. */
private class Disc(val radius: Double) {
    val reach = radius.toInt()
    private val points = (-reach..reach).flatMap { dy -> (-reach..reach).map { dx -> dx to dy } }.filter { (dx, dy) -> dx * dx + dy * dy <= radius * radius }
    private fun spread(point: Pair<Int, Int>) = (point.first * point.first + point.second * point.second) / (radius * radius)
    val dy = points.map { it.second }.toIntArray()
    val shift = points.map { (dx, dy) -> dy * TILE + dx }.toIntArray()
    val inner = points.map { spread(it) <= 0.3 }.toBooleanArray()
    val outer = points.map { spread(it) >= 0.65 }.toBooleanArray()
    val sector = points.map { (dx, dy) -> if (spread(dx to dy) < 0.5) -1 else (if (dx >= 0) 1 else 0) + (if (dy >= 0) 2 else 0) + (if (abs(dx) > abs(dy)) 4 else 0) }.toIntArray()
}
private val DISCS = listOf(Disc(5.0), Disc(6.0), Disc(7.2))
private const val MIN_AROUND = 6 // secteurs sur 8

private class Candidate(val kind: Char, val x: Int, val y: Int, val score: Double)

/** Notre étiquette large est-elle posée sur cette case ? Son bord foncé est reconnu à droite, au-delà de la place d'une étroite. */
private fun ourLabel(frame: Frame, box: Box): Boolean {
    val zone = labelZone(box)
    val y = zone.centerY
    if (y !in 0 until frame.height) return false
    return (zone.x + zone.width * 85 / 100..zone.right).any { x ->
        x in 0 until frame.width && listOf(-zone.height / 6, 0, zone.height / 6).all { d ->
            y + d in 0 until frame.height && close(frame.pixels[(y + d) * frame.width + x], LABEL_EDGE)
        }
    }
}

/** Lit les pastilles M ou N, F et R, toujours dans cet ordre en bas de la case. */
internal fun readBadges(frame: Frame, box: Box): Badges? {
    val pixels = frame.scaled(box, TILE)
    // Le coin de notre étiquette ne compte pas : sa couleur ne doit pas passer pour une pastille.
    val end = if (ourLabel(frame, box)) TILE * 41 / 100 else TILE * 31 / 100
    for (y in TILE * 68 / 100 until TILE) for (x in 0 until if (y < TILE * 74 / 100) TILE * 41 / 100 else end) pixels[y * TILE + x] = 0x808080
    val kinds = IntArray(pixels.size) { if (it < TILE * 60 / 100 * TILE) -1 else KINDS.indexOf(badgeKind(pixels[it])) }
    val lights = BooleanArray(pixels.size) { pixels[it].let { c -> min(c.r, min(c.g, c.b)) >= 150 } }
    // Nombre de points colorés au-dessus et à gauche : dit tout de suite s'il peut y avoir une pastille à un endroit.
    val sums = IntArray((TILE + 1) * (TILE + 1))
    for (y in 0 until TILE) for (x in 0 until TILE) sums[(y + 1) * (TILE + 1) + x + 1] =
        sums[y * (TILE + 1) + x + 1] + sums[(y + 1) * (TILE + 1) + x] - sums[y * (TILE + 1) + x] + if (kinds[y * TILE + x] >= 0) 1 else 0
    val counts = IntArray(KINDS.length); val sectorSize = IntArray(8); val sectorKinds = IntArray(KINDS.length * 8)
    val found = mutableListOf<Candidate>()
    val faint = mutableListOf<Candidate>()
    for (disc in DISCS) {
        val radius = disc.radius; val reach = disc.reach
        for (cy in (TILE * 0.74).toInt()..(TILE * 0.95).toInt()) for (cx in reach until TILE - reach) {
            val y0 = (cy - reach) * (TILE + 1); val y1 = (min(TILE - 1, cy + reach) + 1) * (TILE + 1)
            val colored = sums[y1 + cx + reach + 1] - sums[y1 + cx - reach] - sums[y0 + cx + reach + 1] + sums[y0 + cx - reach]
            if (colored * 100 < reach * reach * 12) continue // même tous dans le rond, trop peu pour une pastille douteuse
            counts.fill(0); sectorSize.fill(0); sectorKinds.fill(0)
            var total = 0
            var light = 0
            var inner = 0; var innerLight = 0
            var outer = 0; var outerLight = 0
            for (p in disc.shift.indices) {
                if (cy + disc.dy[p] >= TILE) break
                val index = cy * TILE + cx + disc.shift[p]
                total++
                val isLight = lights[index]
                if (isLight) light++
                if (disc.inner[p]) { inner++; if (isLight) innerLight++ }
                if (disc.outer[p]) { outer++; if (isLight) outerLight++ }
                val kind = kinds[index]
                if (kind >= 0) counts[kind]++
                val sector = disc.sector[p]
                if (sector >= 0) {
                    sectorSize[sector]++
                    if (kind >= 0) sectorKinds[kind * 8 + sector]++
                }
            }
            // Une pastille contient une lettre blanche ; un pet de la même couleur, non.
            val lightShare = light / total.toDouble()
            if (lightShare !in 0.04..0.55) continue
            // La lettre est au centre. Une patte colorée sur fond blanc fait l'inverse.
            val centered = innerLight * outer > outerLight * inner
            KINDS.forEachIndexed { i, kind ->
                val share = counts[i] / total.toDouble()
                // La couleur doit faire tout le tour de la lettre.
                val around = (0 until 8).count { sectorKinds[i * 8 + it] >= sectorSize[it] * 0.25 }
                val candidate = Candidate(kind, cx, cy, share + min(lightShare, 0.3) + radius / TILE)
                if (share > 0.36 && centered && around >= MIN_AROUND) found += candidate else if (share > 0.12) faint += candidate
            }
        }
    }
    val peaks = mutableListOf<Candidate>()
    found.sortedByDescending { it.score }.forEach { c ->
        if (peaks.none { it.kind == c.kind && abs(it.x - c.x) <= TILE * 0.09 && abs(it.y - c.y) <= TILE * 0.06 }) peaks += c
    }
    // Le chapeau violet (accessoire porté) est un bloc plein ; un M n'a que des traits fins.
    fun solid(c: Candidate) = (c.y - 6..c.y + 2).any { y -> (c.x - 6..c.x + 2).any { x ->
        (0 until 4).all { dy -> (0 until 5).all { dx ->
            val i = (y + dy) * TILE + x + dx
            x >= 0 && x + dx < TILE && y + dy < TILE && min(pixels[i].r, min(pixels[i].g, pixels[i].b)) >= 150
        } }
    } }
    peaks.removeAll { it.kind == 'M' && solid(it) }
    val growths = listOf(null) + peaks.filter { it.kind in "NOM" }
    val flies = listOf(null) + peaks.filter { it.kind == 'F' }
    val rides = listOf(null) + peaks.filter { it.kind == 'R' }
    var best = emptyList<Candidate>()
    var bestScore = 0.0
    for (g in growths) for (f in flies) for (r in rides) {
        val chain = listOfNotNull(g, f, r)
        if (chain.isEmpty() || chain.last().x < TILE * 0.62) continue
        if (chain.zipWithNext().any { (a, b) -> (b.x - a.x) / TILE.toDouble() !in 0.13..0.31 || abs(a.y - b.y) > TILE * 0.09 }) continue
        val score = chain.sumOf { it.score - 0.35 }
        if (score > bestScore) { best = chain; bestScore = score }
    }
    val letters = best.map { it.kind }
    // Une pastille à moitié lisible juste à gauche : la variante, donc la value, serait peut-être fausse.
    val first = best.firstOrNull()
    if (first == null) {
        // Au moins deux pastilles douteuses alignées : il y a sans doute des badges illisibles.
        val doubtful = faint.any { b ->
            b.kind in "FR" && b.x >= TILE * 0.55 && faint.any { a ->
                a.kind in (if (b.kind == 'R') "FNOM" else "NOM") &&
                    (b.x - a.x) / TILE.toDouble() in 0.13..0.25 && abs(a.y - b.y) <= TILE * 0.05
            }
        }
        if (doubtful) return null
    }
    if (first != null && first.kind in "FR") {
        val missing = if (first.kind == 'R') "FNOM" else "NOM"
        if (faint.any { it.kind in missing && (first.x - it.x) / TILE.toDouble() in 0.13..0.25 && abs(first.y - it.y) <= TILE * 0.05 }) return null
    }
    val growth = when {
        'N' in letters -> Growth.NEON
        'M' in letters || 'O' in letters -> Growth.MEGA
        else -> Growth.NORMAL
    }
    return Badges(growth, 'F' in letters, 'R' in letters)
}

private const val KINDS = "FRNOM"

/** Mega est violet (M) dans le trade et orange (O) dans l'inventaire. */
private fun badgeKind(color: Int): Char {
    val high = max(color.r, max(color.g, color.b))
    val low = min(color.r, min(color.g, color.b))
    if (high < 107 || high == low) return '.'
    val saturation = (high - low) / high.toDouble()
    val delta = (high - low).toDouble()
    val hue = (60 * when (high) {
        color.r -> (color.g - color.b) / delta
        color.g -> 2 + (color.b - color.r) / delta
        else -> 4 + (color.r - color.g) / delta
    } + 360) % 360
    return when {
        saturation >= 0.30 && hue in 62.0..110.0 -> 'N'
        saturation < 0.36 -> '.'
        hue in 188.0..225.0 -> 'F'
        hue in 305.0..348.0 -> 'R'
        hue in 10.0..38.0 && high > 178 -> 'O'
        hue in 248.0..285.0 -> 'M'
        else -> '.'
    }
}

/** Empreinte visuelle d'un pet, sans la bande du bas (badges et notre étiquette) ni les coins du haut. */
@Serializable
class Fingerprint internal constructor(private val colors: IntArray) {
    /** 0 pour deux images identiques ; plus c'est grand, plus elles diffèrent. */
    fun distance(other: Fingerprint): Double {
        var best = Double.MAX_VALUE
        // Les bords détectés varient un peu d'une capture à l'autre.
        for (dy in -SHIFT..SHIFT) for (dx in -SHIFT..SHIFT) best = min(best, distance(other, dx, dy))
        return best
    }

    /** Presque rien n'est dessiné : l'image n'était pas encore chargée. */
    val blank get() = colors.count { it == WHITE } > colors.size * 0.97

    /** La même image que [bright], seulement assombrie par le jeu (case survolée ou choisie). */
    fun dimmed(bright: Fingerprint): Boolean {
        val light = colors.maxOf { min(it.r, min(it.g, it.b)) }
        if (light !in 110..230) return false
        fun up(v: Int) = min(255, v * 245 / light)
        val restored = Fingerprint(colors.map {
            val r = up(it.r); val g = up(it.g); val b = up(it.b)
            if (min(r, min(g, b)) >= 212) WHITE else (r shl 16) or (g shl 8) or b
        }.toIntArray())
        return restored.distance(bright) <= 14
    }

    private fun distance(other: Fingerprint, dx: Int, dy: Int): Double {
        var sum = 0
        var count = 0
        for (y in SHIFT until (GRID * 0.7).toInt()) for (x in SHIFT until GRID - SHIFT) {
            if (y < GRID * 0.28 && (x < GRID * 0.5 || x > GRID * 0.68)) continue // cadenas, « x2 », coin coloré
            val a = colors[y * GRID + x]
            val b = other.colors[(y + dy) * GRID + x + dx]
            if (a == WHITE && b == WHITE) continue // le fond commun ne prouve rien
            sum += abs(a.r - b.r) + abs(a.g - b.g) + abs(a.b - b.b)
            count++
        }
        return if (count == 0) 255.0 else sum / (count * 3.0)
    }

    companion object {
        private const val GRID = 24
        private const val SHIFT = 2
        private const val WHITE = 0xFFFFFF
        fun of(frame: Frame, box: Box) = Fingerprint(frame.scaled(box, GRID).map {
            if (min(it.r, min(it.g, it.b)) >= 212) WHITE else it
        }.toIntArray())
    }
}

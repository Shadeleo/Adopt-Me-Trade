package fr.shadeleo.petvalues

import java.util.concurrent.Executor
import kotlin.math.abs
import kotlin.math.max

/**
 * Une case visible. [cut] : nombre de pixels cachés en haut, quand la case sort de la fenêtre.
 * [guessed] : ses bords sont cachés (fiche du jeu par-dessus), sa place vient des autres colonnes.
 */
data class Tile(val box: Box, val cut: Int, val guessed: Boolean = false)

/**
 * La grille du sac, mémorisée une fois trouvée. Pendant un défilement seules les lignes bougent :
 * les retrouver demande bien moins de travail que de tout analyser.
 */
class Grid(
    val columns: List<Int>, val size: Int, val zone: Box, val tabs: Box, private val background: Int,
    /** Bouton orange de l'onglet ouvert, et son rang parmi les dix onglets. */
    val active: Box, val index: Int = 1,
) {
    fun moved(dx: Int, dy: Int) = Grid(columns.map { it + dx }, size, zone.moved(dx, dy), tabs.moved(dx, dy), background, active.moved(dx, dy), index)

    /** La même grille au même endroit, à la précision de la lecture près. Le bas ne compte pas : une fiche peut le cacher. */
    fun samePlace(other: Grid): Boolean {
        fun near(a: Int, b: Int) = abs(a - b) <= max(2, size / 24)
        return near(size, other.size) && near(columns.first(), other.columns.first()) && near(tabs.x, other.tabs.x) && near(active.width, other.active.width) &&
            // Une rangée d'onglets cachée déplacerait le haut : le bouton ouvert, lui, suffit s'il est le même.
            if (index == other.index) near(active.y, other.active.y) else near(tabs.y, other.tabs.y)
    }

    /** Ce que contient l'onglet ouvert, null si tout est possible. */
    val types get() = tabTypes(index)
    val petsTab get() = index == 1

    /** Hauteur d'une rangée d'onglets, null s'il en manque : une partie est alors cachée. */
    private val tabPitch get() = ((tabs.height - active.height) / 4.0).takeIf { abs(it - active.width * 0.786) <= active.width * 0.12 }

    /** Là où l'on voit vraiment les pets : en bas, le jeu les efface en fondu au niveau du dernier onglet, avant le cadre. */
    val window get() = if (tabPitch == null) zone else Box(zone.x, zone.y, zone.width, (minOf(zone.bottom, tabs.bottom + size / 16) - zone.y).coerceAtLeast(size))

    /** Un autre onglet vient d'être ouvert : la grille reste au même endroit, inutile de tout rechercher. */
    fun switched(frame: Frame): Grid? {
        val pitch = tabPitch ?: return null
        val open = (0 until 10).map { i ->
            i to Box(if (i % 2 == 0) tabs.x else tabs.right - active.width, tabs.y + (i / 2 * pitch).toInt(), active.width, active.height)
        }.filter { (_, box) -> share(frame, box, ::isOrange) > 0.25 }
        val (i, box) = open.singleOrNull() ?: return null
        return Grid(columns, size, zone, tabs, background, box, i)
    }

    private fun share(frame: Frame, box: Box, test: (Int) -> Boolean): Double {
        var yes = 0; var total = 0
        for (y in max(0, box.y) until minOf(frame.height, box.bottom) step 3) for (x in max(0, box.x) until minOf(frame.width, box.right) step 3) {
            total++
            if (test(frame.pixels[y * frame.width + x])) yes++
        }
        return if (total == 0) 0.0 else yes / total.toDouble()
    }

    enum class Tab { OPEN, CHANGED, HIDDEN }

    /** L'onglet est-il toujours ouvert ? HIDDEN : une fiche du jeu passe devant, ou le sac s'est fermé. */
    fun tab(frame: Frame): Tab {
        var orange = 0; var green = 0; var total = 0
        for (y in max(0, active.y) until minOf(frame.height, active.bottom) step 3) for (x in max(0, active.x) until minOf(frame.width, active.right) step 3) {
            val color = frame.pixels[y * frame.width + x]
            total++
            if (isOrange(color)) orange++ else if (isGreen(color)) green++
        }
        return when {
            orange * 4 > total -> Tab.OPEN
            green * 4 > total -> Tab.CHANGED
            else -> Tab.HIDDEN
        }
    }

    fun tiles(frame: Frame): List<Tile> {
        val found = columns.map { column(frame, it) }
        val pitch = columns.zipWithNext { a, b -> b - a }.minOrNull() ?: return found.flatten()
        // Toutes les colonnes défilent ensemble : une colonne en partie cachée suit les autres.
        val tops = found.flatten().map { it.box.y }
        // Certaines cases (le « + ») ont deux pixels d'écart : la hauteur la plus partagée fait foi.
        val row = tops.maxWithOrNull(compareBy({ y -> tops.count { aligned(it - y, pitch, 1) } }, { y -> tops.count { aligned(it - y, pitch) } })) ?: return emptyList()
        val first = row - (row - zone.y + size) / pitch * pitch
        val rows = generateSequence(first) { it + pitch }.takeWhile { it + size <= minOf(frame.height, zone.bottom) }
            .filter { it + size * 78 / 100 > zone.y }.toList()
        return found.flatMapIndexed { i, column ->
            // Toutes à la hauteur exacte de la ligne : une bordure en retard ne décale plus une case.
            val good = column.filter { aligned(it.box.y - row, pitch) }.map { tile ->
                val off = Math.floorMod(tile.box.y - row + 3, pitch) - 3
                if (abs(off) <= 1) tile else tile.copy(box = tile.box.moved(0, -off))
            }
            good + rows.filter { y -> good.none { abs(it.box.y - y) < size / 2 } && uncovered(frame, columns[i], y, pitch) }
                .map { Tile(Box(columns[i], it, size, size), max(0, zone.y - it), guessed = true) }
        }
    }

    /** Le bord gauche de la case est-il visible, à la hauteur de l'étiquette ? Sinon elle se poserait sur la fiche du jeu. */
    private fun uncovered(frame: Frame, x: Int, y: Int, pitch: Int): Boolean {
        val edge = x - (pitch - size) / 2
        return edge in 0 until frame.width && listOf(80, 88, 95).all {
            val line = y + size * it / 100
            line < zone.y || line in 0 until frame.height && close(frame.pixels[line * frame.width + edge], background)
        }
    }

    /** Plus aucun pet à cette place : seulement le fond du sac. */
    fun blank(frame: Frame, box: Box): Boolean {
        var plain = 0; var total = 0
        for (y in max(max(0, zone.y), box.y) until minOf(frame.height, box.bottom) step 4) for (x in max(0, box.x) until minOf(frame.width, box.right) step 4) {
            total++
            if (close(frame.pixels[y * frame.width + x], background)) plain++
        }
        return plain * 20 > total * 19
    }

    private fun ours(frame: Frame, xs: IntProgression, y: Int) = y in 0 until frame.height &&
        xs.count { x -> frame.pixels[y * frame.width + x].let { close(it, FITS_COLOR) || close(it, TOO_MUCH_COLOR) || close(it, CLOSE_COLOR) } } * 2 >= xs.count()

    /** Lignes d'une case (sur [count]) où passe une de nos bordures. */
    fun crossed(frame: Frame, box: Box, count: Int): BooleanArray {
        val xs = (box.x + size * 42 / 100 until minOf(frame.width, box.x + size * 92 / 100)) step max(1, size / 20)
        return BooleanArray(count) { row -> (box.y + row * box.height / count until box.y + (row + 1) * box.height / count).any { ours(frame, xs, it) } }
    }

    private fun aligned(distance: Int, pitch: Int, margin: Int = 3) = Math.floorMod(distance + margin, pitch) <= 2 * margin

    private fun column(frame: Frame, x: Int): List<Tile> {
        // À droite seulement : nos étiquettes, à gauche, peuvent déborder entre deux cases en plein défilement.
        val xs = (x + size * 42 / 100 until minOf(frame.width, x + size * 92 / 100)) step max(1, size / 40)
        val count = xs.count()
        if (count == 0 || x < 0) return emptyList()
        val tiles = mutableListOf<Tile>()
        var top = -1
        var first = true
        val start = max(0, zone.y)
        val end = minOf(frame.height, zone.bottom)
        // 0 : case, 1 : fond, 2 : une de nos bordures, restée un instant en retard sur le défilement.
        val rows = IntArray(end - start + 1) { i ->
            val y = start + i
            if (y == end || xs.count { close(frame.pixels[y * frame.width + it], background) } >= count * 0.9) 1
            else if (ours(frame, xs, y)) 2 else 0
        }
        val border = BooleanArray(rows.size) { rows[it] == 2 }
        // Une bordure entourée de fond compte comme du fond, sinon comme une partie de la case.
        for (i in rows.indices) if (rows[i] == 2) {
            var j = i
            while (rows[j] == 2) j++
            val gap = (i == 0 || rows[i - 1] == 1) && rows[j] == 1
            for (k in i until j) rows[k] = if (gap) 1 else 0
        }
        for (y in start..end) {
            val gap = rows[y - start] == 1
            if (!gap) { if (top < 0) top = y; continue }
            if (top < 0) continue
            val height = y - top
            if (height > size / 20) {
                val whole = abs(height - size) <= size / 25 + 1
                // La première case peut sortir par le haut : c'est alors son bas qui donne sa position.
                if (first && top - start < size / 5 && (whole || height in size / 4 until size)) {
                    tiles += Tile(Box(x, y - size, size, size), max(0, size - height).let { if (it <= 2) 0 else it })
                } else if (whole) {
                    // Bordure en retard qui dépasse en haut : c'est le bas de la case qui dit vrai.
                    val late = height > size + 1 && border[top - start]
                    tiles += Tile(Box(x, if (late) y - size else top, size, size), 0)
                }
                first = false
            }
            top = -1
        }
        return tiles
    }
}

/**
 * Lit les cases d'une [Grid]. Un pet déjà vu est retrouvé par son image, sans nouvelle analyse.
 * Un nouveau pet est analysé par [worker], pour que les étiquettes suivent le défilement sans attendre.
 * Une value affichée reste affichée tant que sa case est là, même cachée, survolée ou relue.
 */
class GridReader(private var appraiser: Appraiser, private val types: Set<String>? = null, private val worker: Executor = Executor(Runnable::run),
                 /** Une case lue au calme que rien dans la base ne permet de reconnaître. */
                 private val onUnknown: (Frame, Set<String>?) -> Unit = { _, _ -> }) {
    private class Known(val pixels: IntArray, val hasPet: Boolean, val sure: Boolean) {
        /** Objet doré sur case dorée, ou très fin : il en ressemble à beaucoup d'autres, il faut la même image. */
        val faint by lazy { Catalog.drawn(pixels) < 45 }
        /** Null tant que l'analyse n'est pas finie. */
        @Volatile var slot: SlotValue? = null
        /** Les réglages ont changé : à relire à la prochaine occasion, sans cacher l'ancienne value. */
        var stale = false
    }

    /** [calm] : lu sans défilement. Une lecture en mouvement ne suffit pas pour retirer une value. */
    private class Found(val tile: Tile, val slot: SlotValue?, val empty: Boolean, val calm: Boolean = true, val pixels: IntArray? = null)

    private val objects = types != null && PETS !in types

    /** Augmente à chaque analyse finie : l'écran n'a pas bougé, mais il y a du nouveau à montrer. */
    val progress = java.util.concurrent.atomic.AtomicInteger()
    /** L'image de chaque case étiquetée, au dernier passage. */
    private var looks = emptyMap<Box, IntArray>()

    private val known = ArrayDeque<Known>()
    private var lastBoxes = emptySet<Box>()
    private var shown = emptyList<SlotValue>()

    /** Nouvelles values ou nouveaux noms : rien ne disparaît, tout est relu en arrière-plan. */
    fun use(next: Appraiser) {
        if (next === appraiser) return
        appraiser = next
        known.forEach { it.stale = true }
    }

    /** Étiquettes déjà à l'écran à l'ouverture du sac. */
    fun seed(labels: List<SlotValue>) { shown = labels }

    fun read(frame: Frame, grid: Grid): List<SlotValue> {
        val found = grid.tiles(frame).map { tile ->
            when {
                tile.guessed && grid.blank(frame, tile.box) -> Found(tile, null, true)
                tile.guessed -> Found(tile, recall(frame, tile, grid.crossed(frame, tile.box, SIZE)), false, calm = false)
                else -> read(frame, tile, grid.crossed(frame, tile.box, SIZE), still = tile.box in lastBoxes)
            }
        }
        lastBoxes = found.map { it.tile.box }.toSet()
        shown = keep(found, grid).map(appraiser::revalue)
        val before = looks
        looks = shown.mapNotNull { slot ->
            val pixels = found.firstOrNull { it.tile.box == slot.box && it.tile.cut == 0 && it.slot?.value != null }?.pixels ?: before[slot.box]
            pixels?.let { slot.box to it }
        }.toMap()
        // Tout ce qui est vu a son icône, même le temps de l'analyse.
        val waiting = found.filter { !it.empty && !it.tile.guessed && it.tile.cut < it.tile.box.height / 2 }.map { it.tile.box }
            .filter { box -> shown.none { it.box.x == box.x && abs(it.box.y - box.y) < box.height / 2 } }
        return shown + waiting.map { SlotValue(it, null, null, null) }
    }

    /** Complète la lecture avec les étiquettes précédentes, déplacées comme le reste du sac. */
    private fun keep(found: List<Found>, grid: Grid): List<SlotValue> {
        val fresh = found.mapNotNull { it.slot }
        if (shown.isEmpty()) return fresh
        val votes = shown.flatMap { old ->
            fresh.filter { it.id != null && it.id == old.id && it.box.x == old.box.x && it.badges == old.badges }.map { it.box.y - old.box.y }
        }
        val near = votes.maxWithOrNull(compareBy({ v -> votes.count { abs(it - v) <= 1 } }, { -abs(it) }))
        val still = found.isEmpty() || found.any { f -> shown.any { it.box.x == f.tile.box.x && abs(it.box.y - f.tile.box.y) <= 1 } }
        val shift = near ?: if (still) 0 else return fresh
        val result = mutableListOf<SlotValue>()
        val used = mutableSetOf<SlotValue>()
        val moved = mutableMapOf<Box, IntArray>()
        for (old in shown) {
            val box = old.box.moved(0, shift)
            val here = found.firstOrNull { it.tile.box.x == box.x && abs(it.tile.box.y - box.y) < box.height / 3 }
            val now = here?.slot
            // Un pixel d'écart n'est pas un défilement : l'étiquette ne tremble pas.
            val place = if (here == null || abs(here.tile.box.y - old.box.y) <= 1 && shift in -1..1) box.takeIf { shift !in -1..1 } ?: old.box else here.tile.box
            looks[old.box]?.let { moved[place] = it }
            when {
                here?.empty == true && here.calm -> {}
                now == null -> if (visible(place, grid)) result += old.copy(box = place)
                else -> {
                    used += now
                    // Le même pet, momentanément illisible (survolé, animé...), garde sa value.
                    // (sauf si elle avait été devinée sur une case à moitié cachée : maintenant entière, la case a tranché)
                    val same = now.value == null && old.value != null && !here.calm && old.box in looks || now.value == null && old.value != null && old.print != null && now.print != null && (now.print.distance(old.print) <= 36 || now.print.dimmed(old.print)) ||
                        now.value == null && old.value != null && here.pixels != null && looks[old.box]?.let { alike(it, here.pixels) } == true
                    result += (if (same) old else now).copy(box = place)
                }
            }
        }
        looks = moved
        return result + fresh.filter { it !in used }
    }

    /** Le même dessin à la même place, même assombri, animé ou un peu caché. */
    private fun alike(old: IntArray, now: IntArray): Boolean {
        fun light(pixels: IntArray) = pixels.maxOf { minOf(it.r, it.g, it.b) }.coerceAtLeast(1)
        val a = light(old); val b = light(now)
        fun up(v: Int) = minOf(255, v * a / b)
        var drawn = 0; var other = 0
        for (y in 1 until SIZE - 1) for (x in LEFT until SIZE - 1) {
            val p = old[y * SIZE + x]
            val q = now[y * SIZE + x].let { (up(it.r) shl 16) or (up(it.g) shl 8) or up(it.b) }
            if (minOf(p.r, p.g, p.b) >= 235 && minOf(q.r, q.g, q.b) >= 235) continue
            drawn++
            if (different(p, q)) other++
        }
        return drawn >= 12 && other * 4 <= drawn
    }

    private fun visible(box: Box, grid: Grid) = labelZone(box).let { it.bottom > grid.zone.y && it.y < grid.zone.bottom }

    private fun read(frame: Frame, tile: Tile, crossed: BooleanArray, still: Boolean): Found {
        val pixels = frame.scaled(tile.box, SIZE)
        val firstRow = if (tile.cut == 0) 0 else tile.cut * SIZE / tile.box.height + 1
        val best = known.map { it to differences(it, pixels, firstRow, crossed) }.minByOrNull { it.second }
        val match = best?.takeIf { it.second <= MAX_DIFFERENT }?.first
        // Une case lue en mouvement, ou avant un changement de réglage, est relue une fois immobile.
        val again = match != null && tile.cut == 0 && still && (!match.sure || match.stale)
        // Un « ? » ne s'affiche que s'il est certain : lu sans mouvement, et l'analyse finie.
        fun slot(of: Known?) = of?.slot?.takeIf { it.value != null || of.sure }?.copy(box = tile.box)
        if (match != null && !again) return Found(tile, slot(match), !match.hasPet, match.sure, pixels)
        // Une bordure en retard traverse le pet : on attend qu'elle soit à sa place pour l'analyser.
        if (tile.cut > 0 || (2 until SIZE - 2).any { crossed[it] }) return Found(tile, slot(match), false, false, pixels)
        val fresh = Known(pixels, if (objects) hasThing(pixels) else hasPet(pixels), still)
        if (match != null) { fresh.slot = match.slot; known.remove(match) }
        known.addLast(fresh)
        if (known.size > 1500) known.removeFirst()
        if (!fresh.hasPet) fresh.slot = null
        else {
            val copy = frame.cropped(tile.box)
            val current = appraiser
            worker.execute {
                val slot = current.appraise(copy, Box(0, 0, copy.width, copy.height), types)
                // Déjà reconnu à l'arrêt, et maintenant hésitant sur la même image : on ne perd pas la value.
                // Sauf un objet retrouvé d'une ouverture précédente : s'il n'est pas confirmé, il a pu être confondu.
                if (slot.value != null || objects && match?.stale == true || match?.sure != true || fresh.slot?.value == null) fresh.slot = slot
                progress.incrementAndGet()
                if (still && slot.id == null) onUnknown(copy, types)
            }
        }
        return Found(tile, slot(fresh), !fresh.hasPet, still, pixels)
    }

    /** Les images reconnues, à garder pour la prochaine ouverture de l'app. */
    fun remembered(): List<Seen> = known.toList().mapNotNull { known ->
        val slot = known.slot?.takeIf { known.sure && it.value != null } ?: return@mapNotNull null
        Seen(known.pixels, slot.id ?: return@mapNotNull null, slot.badges)
    }

    /** Affichées aussitôt, puis vérifiées en arrière-plan à la première occasion. */
    fun remember(seen: List<Seen>) = seen.forEach {
        known.addLast(Known(it.pixels, hasPet = true, sure = true).apply {
            slot = SlotValue(Box(0, 0, SIZE, SIZE), null, Fingerprint.of(Frame(SIZE, SIZE, it.pixels), Box(0, 0, SIZE, SIZE)), it.badges, id = it.id).let(appraiser::revalue)
            stale = true
        })
    }

    /** Une case en partie cachée n'est jamais analysée : elle garde sa value si ce qui dépasse suffit à la retrouver. */
    private fun recall(frame: Frame, tile: Tile, crossed: BooleanArray): SlotValue? {
        val pixels = frame.scaled(tile.box, SIZE)
        val firstRow = if (tile.cut == 0) 0 else tile.cut * SIZE / tile.box.height + 1
        val total = (SIZE - firstRow) * (SIZE - LEFT)
        val near = known.filter { it.slot?.value != null && !(objects && it.faint) }.map { it to common(it.pixels, pixels, firstRow, crossed) }
            .filter { it.second >= total * 0.4 }.sortedByDescending { it.second }
        val (first, score) = near.firstOrNull() ?: return null
        val rival = near.firstOrNull { it.first.slot?.id != first.slot?.id || it.first.slot?.badges != first.slot?.badges }
        return first.slot?.copy(box = tile.box)?.takeIf { rival == null || score - rival.second >= total / 8 }
    }

    /** Carrés identiques, si assez d'entre eux montrent le pet lui-même et pas seulement le fond. */
    private fun common(a: IntArray, b: IntArray, firstRow: Int, crossed: BooleanArray): Int {
        var same = 0
        var telling = 0
        var all = 0
        for (y in maxOf(1, firstRow) until SIZE - 1) if (!crossed[y]) for (x in LEFT until SIZE - 1) {
            val p = a[y * SIZE + x]
            val dark = minOf(p.r, p.g, p.b) < 170
            if (dark) all++
            if (gap(p, b[y * SIZE + x]) > 60) continue
            same++
            if (dark) telling++
        }
        return if (telling >= 25 && telling * 5 >= all * 2) same else 0
    }

    private fun different(p: Int, q: Int) = abs(p.r - q.r) > 56 || abs(p.g - q.g) > 56 || abs(p.b - q.b) > 56
    private fun gap(p: Int, q: Int) = abs(p.r - q.r) + abs(p.g - q.g) + abs(p.b - q.b)

    /** Nombre de petits carrés vraiment différents, hors de la bande de gauche où passent nos étiquettes. */
    private fun differences(old: Known, b: IntArray, firstRow: Int, crossed: BooleanArray): Int {
        val a = old.pixels
        var count = 0; var sum = 0; var cells = 0
        for (y in maxOf(1, firstRow) until SIZE - 1) if (!crossed[y]) for (x in LEFT until SIZE - 1) {
            val p = a[y * SIZE + x]; val q = b[y * SIZE + x]
            if (different(p, q) && ++count > MAX_DIFFERENT) return count
            // Le fond commun ne prouve rien : seul le dessin compte.
            if (minOf(p.r, p.g, p.b) < 235 || minOf(q.r, q.g, q.b) < 235) { sum += gap(p, q); cells++ }
        }
        // D'une case coupée, il ne dépasse parfois que quelques traits : ils ne prouvent rien.
        if (firstRow > 0 && (cells < 30 || count * 12 > cells)) return MAX_DIFFERENT + 1
        if (old.faint && (count > 0 || sum > cells * 9)) return MAX_DIFFERENT + 1
        // Le bas de beaucoup d'objets se ressemble (roues, pieds) : il en faut au moins la moitié.
        if (objects && firstRow > SIZE * 55 / 100) return MAX_DIFFERENT + 1
        // Deux objets pâles diffèrent peu en chaque point, mais presque partout.
        return if (cells > 0 && sum > cells * MAX_GAP) MAX_DIFFERENT + 1 else count
    }

    private companion object {
        const val SIZE = 24
        const val LEFT = SIZE * 42 / 100
        const val MAX_GAP = 24
        const val MAX_DIFFERENT = 3 // un badge en change une quinzaine
    }
}

/** Une case du jeu déjà reconnue : son image en 24 x 24 et ce que c'est. */
class Seen(val pixels: IntArray, val id: String, val badges: Badges?)

private fun Frame.cropped(box: Box): Frame {
    val x = max(0, box.x); val y = max(0, box.y)
    val w = minOf(width, box.right) - x; val h = minOf(height, box.bottom) - y
    return Frame(w, h, IntArray(w * h) { pixels[(y + it / w) * width + x + it % w] })
}

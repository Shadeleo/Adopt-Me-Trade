package fr.shadeleo.petvalues

import kotlinx.serialization.json.Json
import kotlin.math.abs

/** Image du catalogue, 72 x 72, avec transparence (0xAARRGGBB). */
class CatalogImage(val id: String, val pixels: IntArray, val type: String = PETS)

/**
 * Reconnaît un pet ou un objet du jeu d'après les images du catalogue : le jeu montre le même dessin, un peu
 * plus petit et sur un fond clair ou doré.
 */
class Catalog(images: List<CatalogImage>) {
    /** Une image à plusieurs tailles, 0xAARRGGBB, et le dessin d'origine pour les comparaisons fines. */
    private class Pet(val id: String, val type: String, val shapes: List<IntArray>, private val vagueOnWhite: Boolean, private val vagueOnGold: Boolean, val pixels: IntArray) {
        fun vague(gold: Boolean) = if (gold) vagueOnGold else vagueOnWhite
    }
    data class Match(val id: String, val score: Double, val vague: Boolean = false, val expected: Boolean = true) {
        /** Un objet étranger à l'onglet ouvert doit ressembler nettement plus que ceux qu'on y attend. */
        val rank get() = if (expected) score else score * 1.3 + 4
    }

    /** Une case prête à comparer : quels carrés montrent le fond, et la couleur de ce fond à chaque ligne. */
    private class Tile(val pixels: IntArray) {
        val gold = EDGE.filter { pixels[it] != 0 }.let { edge -> edge.count { golden(pixels[it]) } * 3 > edge.size }
        val plain = BooleanArray(pixels.size) { background(pixels[it], gold) }
        val back = IntArray(GRID) { y ->
            val row = (2 until GRID - 2).map { y * GRID + it }.filter { plain[it] }.map { pixels[it] }
            if (row.size < 3) 0xFAFAFA else (row.sumOf { it.r } / row.size shl 16) or (row.sumOf { it.g } / row.size shl 8) or (row.sumOf { it.b } / row.size)
        }
    }

    private val pets = images.parallelStream().map { image ->
        val shapes = SCALES.map { shape(image.pixels, it) }
        // Une image presque vide (potion transparente, fil très fin) ressemblerait à n'importe quoi.
        fun vague(gold: Boolean) = zone(image.type != PETS).count { i -> shapes[3][i].let { it ushr 24 > 128 && !background(it, gold) } } < MIN_CELLS
        Pet(image.id, image.type, shapes, vague(false), vague(true), image.pixels)
    }.collect(java.util.stream.Collectors.toList())

    /** Toutes les catégories, sauf les pets. */
    val things = images.map { it.type }.toSet() - PETS

    /** Les meilleurs candidats ; plus le score est petit, plus l'image est proche. */
    fun nearest(frame: Frame, box: Box, count: Int = 2, types: Set<String>? = null): List<Match> =
        nearest(Tile(frame.scaled(box, GRID)), count, types)

    /** Un objet n'a pas de pastilles : on compare aussi le bas de sa case, sauf le coin de notre étiquette. */
    private fun zone(objects: Boolean) = if (objects) whole else compared
    private fun objects(types: Set<String>?) = types != null && PETS !in types

    private fun nearest(tile: Tile, count: Int, types: Set<String>?, without: String? = null): List<Match> {
        val zone = zone(objects(types))
        // Tri rapide sans décalage, une ligne sur deux, puis comparaison précise des meilleurs seulement.
        val half = if (zone === whole) whole else comparedHalf
        val wide = objects(types)
        // Juste après un changement d'onglet, le jeu montre encore l'ancien : on compare toujours avec toute la base.
        val candidates = pets.filter { it.id != without && (if (types == null) !it.vague(tile.gold) else wide || it.type in types && !it.vague(tile.gold)) }
        val rough = DoubleArray(candidates.size) { i ->
            val shapes = candidates[i].shapes
            val expected = !wide || candidates[i].type in types!!
            // Un étranger à l'onglet n'est gardé que s'il est très proche : on l'abandonne vite.
            var best = if (expected) Double.MAX_VALUE else 45.0
            for (s in if (wide && expected) thingScales else petScales) best = minOf(best, score(shapes[s], tile, 0, 0, if (expected) half else wholeHalf, best))
            best
        }
        val sorted = candidates.indices.sortedBy { rough[it] }
        val order = if (!wide) sorted.take(30) else sorted.filter { candidates[it].type in types!! }.take(80) + sorted.filter { candidates[it].type !in types!! }.take(15)
        fun Fit.expected() = types == null || pet.type in types
        fun Fit.match() = Match(pet.id, score, pet.vague(tile.gold), expected())
        val near = order.map { fit(candidates[it], tile, zone) }.sortedBy { it.match().rank }
        // Les premiers seulement : le dessin est replacé au quart de carré près, ce qui sépare mieux deux images proches.
        val fine = near.take(FINE).map { refine(it, tile, zone) } + near.drop(FINE)
        return fine.map { it.match() }.sortedBy { it.rank }.take(count)
    }

    private class Fit(val pet: Pet, val scale: Double, val dx: Double, val dy: Double, val score: Double)

    /** Meilleure taille et meilleure place, à un carré près : on part du centre et on suit la pente. */
    private fun fit(pet: Pet, tile: Tile, zone: IntArray): Fit {
        var best = Double.MAX_VALUE; var at = 0; var bx = 0; var by = 0
        fun attempt(s: Int, dx: Int, dy: Int): Boolean {
            if (s !in pet.shapes.indices || dx !in -2..2 || dy !in -2..2) return false
            val now = score(pet.shapes[s], tile, dx, dy, zone, best)
            if (now >= best) return false
            best = now; at = s; bx = dx; by = dy
            return true
        }
        for (s in pet.shapes.indices) for (dy in -1..1) for (dx in -1..1) if ((s + dx + dy) % 2 == 0) attempt(s, dx, dy)
        do {
            val s = at; val x = bx; val y = by
            var moved = false
            for (d in intArrayOf(-1, 1)) { moved = attempt(s + d, x, y) || moved; moved = attempt(s, x + d, y) || moved; moved = attempt(s, x, y + d) || moved }
        } while (moved)
        return Fit(pet, SCALES[at], bx.toDouble(), by.toDouble(), best)
    }

    private fun refine(start: Fit, tile: Tile, zone: IntArray): Fit {
        var best = start
        var move = 0.5; var zoom = 0.02
        repeat(3) {
            for ((ds, dx, dy) in STEPS) {
                val scale = best.scale + ds * zoom; val x = best.dx + dx * move; val y = best.dy + dy * move
                val now = score(shape(best.pet.pixels, scale, x, y, 3), tile, 0, 0, zone, best.score)
                if (now < best.score) best = Fit(best.pet, scale, x, y, now)
            }
            move /= 2; zoom /= 2
        }
        return best
    }

    private class Key(val tile: IntArray, val types: Set<String>?) {
        override fun equals(other: Any?) = other is Key && types == other.types && tile.contentEquals(other.tile)
        override fun hashCode() = tile.contentHashCode()
    }

    /** Un trade est relu souvent, mais ses cases changent peu. */
    private val memory = object : LinkedHashMap<Key, List<Match>>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key, List<Match>>?) = size > 600
    }

    /** Le pet ou l'objet le plus proche parmi [types] (tous si null) et, s'il est sûr, vrai. Deux pets trop ressemblants ne sont jamais départagés au hasard. */
    fun match(frame: Frame, box: Box, types: Set<String>? = null): Pair<String, Boolean>? =
        look(frame, box, types)?.let { it.first to it.sure }

    /**
     * [first] : le plus proche. [rivals] : tous ceux qui lui ressemblent trop pour être départagés, lui compris.
     * [good] : l'image est assez proche pour que la réponse soit parmi eux.
     */
    class Look(val first: String, val sure: Boolean, val good: Boolean, val rivals: List<String>)

    fun look(frame: Frame, box: Box, types: Set<String>? = null): Look? = look(frame, box, types, null)

    /** [without] : pour les tests, comme si cet objet manquait dans la base. */
    internal fun look(frame: Frame, box: Box, types: Set<String>?, without: String?): Look? {
        // Le bas (badges, notre étiquette) ne compte pas : il ne doit pas provoquer une nouvelle recherche.
        val objects = objects(types)
        val tile = frame.scaled(box, GRID).also { all -> for (i in LABEL_TOP * GRID until all.size) if (!objects || i % GRID < LABEL_RIGHT) all[i] = 0 }
        val seen = Tile(tile)
        val drawn = zone(objects).count { !seen.plain[it] }
        if (drawn < if (objects) MIN_THING else MIN_CELLS) return null
        val near = if (without != null) nearest(seen, RIVALS, types, without) else Key(tile, types).let { key ->
            synchronized(memory) { memory[key] } ?: nearest(seen, RIVALS, types).also { synchronized(memory) { memory[key] = it } }
        }
        val first = near.firstOrNull() ?: return null
        val rank = first.rank
        // Beaucoup d'objets se ressemblent (même dessin, autre couleur) : un petit écart suffit s'il est net en proportion.
        fun clear(other: Double) = other - rank >= MIN_GAP && other >= rank * MIN_RATIO ||
            rank <= 37 && other - rank >= 8 && other >= rank * 1.24 ||
            objects && other - rank >= 5 && other >= rank * 1.6 || objects && rank <= 12 && other - rank >= 3 && other >= rank * 1.6
        val next = near.getOrNull(1)?.rank ?: Double.MAX_VALUE
        val good = when {
            // Doré sur doré, blanc sur blanc : il faut presque la même image, et rien d'autre d'approchant.
            first.vague -> objects && !seen.gold && drawn >= MIN_CELLS && first.score <= 4 && next >= rank + 14
            else -> first.score <= MAX_SCORE && (!objects || drawn >= 80 || first.score <= (if (seen.gold) 14 else 20) || first.score <= 32 && next >= rank * 1.5)
        }
        // Un dessin étranger à l'onglet mais plus ressemblant : le doute reste entier.
        val rivals = near.filter { it === first || !(it.vague && it.score > 12 && it.score > first.score * 1.2 && !seen.gold) && (!clear(it.rank) || it.score < first.score) }
        return Look(first.id, good && rivals.size == 1, good && first.score <= (if (objects) 30 else 34) && rivals.size < RIVALS, rivals.map { it.id })
    }

    /** Le plus ressemblant parmi quelques noms possibles, ou null si on ne peut pas trancher. */
    fun choose(frame: Frame, box: Box, ids: Set<String>): String? {
        val tile = frame.scaled(box, GRID)
        val seen = Tile(tile)
        val near = pets.filter { it.id in ids }.map { pet ->
            pet.id to pet.shapes.minOf { shape -> (-2..2).minOf { dy -> (-2..2).minOf { dx -> score(shape, seen, dx, dy) } } }
        }.sortedBy { it.second }
        val (id, best) = near.firstOrNull() ?: return null
        return id.takeIf { best <= 50 && (near.size == 1 || near[1].second >= best * 1.2) }
    }

    /** Écart moyen entre l'image et la case. Abandonne (résultat énorme) dès qu'il dépasse forcément [limit]. */
    private fun score(shape: IntArray, seen: Tile, dx: Int, dy: Int, zone: IntArray = compared, limit: Double = Double.MAX_VALUE): Double {
        val tile = seen.pixels; val plain = seen.plain
        var sum = 0L
        var weight = 0
        val stop = if (limit > 1e6) Long.MAX_VALUE else (limit * 255 * zone.size).toLong()
        for (i in zone) {
            val sx = i % GRID - dx
            val sy = i / GRID - dy
            val s = if (sx in 0 until GRID && sy in 0 until GRID) shape[sy * GRID + sx] else 0
            val alpha = s ushr 24
            if (alpha > 0) {
                val c = tile[i]
                var gap = (abs(s.r - c.r) + abs(s.g - c.g) + abs(s.b - c.b)) / 3
                if (alpha < 230 || plain[i]) {
                    // Un halo transparent (« Neon ») se mélange au fond clair de la case.
                    val rest = 255 - alpha; val back = seen.back[i / GRID]
                    val r = (s.r * alpha + back.r * rest) / 255; val g = (s.g * alpha + back.g * rest) / 255; val b = (s.b * alpha + back.b * rest) / 255
                    if (alpha < 230) gap = minOf(gap, (abs(r - c.r) + abs(g - c.g) + abs(b - c.b)) / 3)
                    // Une couleur, même pâle, là où la case est vide : ce n'est pas le même dessin.
                    if (plain[i] && gap < 45 && (if (seen.gold) minOf(r, g, b) < 195 && !golden((r shl 16) or (g shl 8) or b) else minOf(r, g, b) < 195)) gap = 45
                }
                sum += alpha * gap
                weight += alpha
            }
            if (!plain[i]) { sum += (255 - alpha) * 90; weight += 255 - alpha } // quelque chose dépasse du dessin
            if (sum > stop) return Double.MAX_VALUE
        }
        return if (weight < 20 * 255) Double.MAX_VALUE else sum.toDouble() / weight
    }

    companion object {
        private const val GRID = 24
        private const val FINE = 5
        private const val RIVALS = 8
        /** Coin de la case réservé à notre étiquette, en petits carrés (voir [labelZone]). */
        private const val LABEL_TOP = 16
        private const val LABEL_RIGHT = 10
        private val STEPS = listOf(Triple(0, -1, 0), Triple(0, 1, 0), Triple(0, 0, -1), Triple(0, 0, 1), Triple(-1, 0, 0), Triple(1, 0, 0))
        private val SCALES = listOf(0.80, 0.84, 0.88, 0.92, 0.96, 1.0)
        // Mesuré sur les captures du jeu : bon pet de 6 à 41, meilleur mauvais pet au moins 1,37 fois plus loin.
        private const val MAX_SCORE = 42.0
        private const val MIN_GAP = 10.0
        private const val MIN_RATIO = 1.35
        private const val MIN_CELLS = 24
        /** Un objet peut être très fin (halo, baguette). */
        private const val MIN_THING = 12
        /** Bord droit d'une case : on n'y voit que le fond, blanc ou doré. */
        private val EDGE = (8 until 20).map { it * GRID + GRID - 2 } + (8 until 16).map { it * GRID + 1 }

        /** Carrés comparés : ni les bords, ni les badges, ni les coins du haut (cadenas, « x2 », coin coloré). */
        private val compared = (0 until GRID * GRID).filter {
            val x = it % GRID; val y = it / GRID
            y in 2 until LABEL_TOP && x in 2 until GRID - 2 && (y >= 7 || x in 12..16)
        }.toIntArray()

        private val whole = (0 until GRID * GRID).filter {
            val x = it % GRID; val y = it / GRID
            y in 2 until 22 && x in 2 until GRID - 2 && (y < LABEL_TOP || x >= LABEL_RIGHT) && (y >= 6 || x >= 9)
        }.toIntArray()

        private val comparedHalf = compared.filter { it / GRID % 2 == 0 }.toIntArray()
        private val wholeHalf = whole.filter { it / GRID % 2 == 0 }.toIntArray()
        private val petScales = intArrayOf(1, 3, 5)
        private val thingScales = intArrayOf(1, 2, 3, 5)

        /** Fond clair ou doré d'une case. */
        private fun background(c: Int, gold: Boolean) = minOf(c.r, c.g, c.b) > 205 || gold && golden(c)
        private fun golden(c: Int) = c.r > 225 && c.g > 165 && c.b < 215 && c.r - c.b > 25 && c.g > c.b

        /** L'image réduite à [scale] et décalée, en moyennant [n] x [n] points par petit carré selon leur opacité. */
        private fun shape(pixels: IntArray, scale: Double, dx: Double = 0.0, dy: Double = 0.0, n: Int = 5): IntArray {
            val xs = IntArray(GRID * n) { ((((it + 0.5) / n - dx) / GRID - 0.5) / scale + 0.5).let { p -> if (p < 0 || p >= 1) -1 else (p * SIDE).toInt() } }
            val ys = IntArray(GRID * n) { ((((it + 0.5) / n - dy) / GRID - 0.5) / scale + 0.5).let { p -> if (p < 0 || p >= 1) -1 else (p * SIDE).toInt() } }
            val shape = IntArray(GRID * GRID)
            for (i in shape.indices) {
                var sa = 0; var sr = 0; var sg = 0; var sb = 0
                for (v in 0 until n) {
                    val y = ys[i / GRID * n + v]
                    if (y >= 0) for (u in 0 until n) {
                        val x = xs[i % GRID * n + u]
                        if (x < 0) continue
                        val p = pixels[y * SIDE + x]
                        val o = p ushr 24
                        sa += o; sr += p.r * o; sg += p.g * o; sb += p.b * o
                    }
                }
                if (sa > 0) shape[i] = (sa / (n * n) shl 24) or (sr / sa shl 16) or (sg / sa shl 8) or (sb / sa)
            }
            return shape
        }

        const val SIDE = 72

        /** Nombre de carrés où l'on voit l'objet lui-même, à droite de notre étiquette. */
        internal fun drawn(tile: IntArray) = Tile(tile).let { seen -> whole.count { it % GRID >= LABEL_RIGHT && !seen.plain[it] } }
    }
}

/** Fichier index.json des images : nom du pet vers nom de l'image. */
fun catalogIndex(text: String): Map<String, String> = Json.decodeFromString<Map<String, String>>(text).also { all ->
    // Seulement des noms simples : un index piégé ne doit pas faire ouvrir un autre fichier, ni un partage réseau.
    val wrong = all.values.firstOrNull { !PLAIN.matches(it) }
    if (wrong != null) throw java.io.IOException("nom d'image incorrect")
}

private val PLAIN = Regex("[^/\\\\:*?\"<>|\\x00-\\x1F]+\\.png")

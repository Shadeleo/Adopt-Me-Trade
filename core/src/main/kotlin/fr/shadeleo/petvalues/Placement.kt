package fr.shadeleo.petvalues

import kotlin.math.abs

/** [part] : la partie utile d'une capture ; [screen] : où elle se trouve vraiment sur l'écran. */
data class Placement(val part: Box, val screen: Box)

/**
 * Où poser une capture de [width] x [height] points sur l'écran, sachant que le jeu occupe [game].
 * Certains téléphones dessinent les jeux en plus petit puis les agrandissent : l'image est alors ramenée à la taille du jeu.
 * [whole] : la capture montre tout l'écran. Renvoie null si les formes ne correspondent pas : mieux vaut attendre que mal placer.
 */
fun placeOnScreen(width: Int, height: Int, game: Box, whole: Boolean): Placement? {
    if (width < 1 || height < 1 || game.width < 1 || game.height < 1) return null
    if (whole) {
        val x = game.x.coerceIn(0, width); val y = game.y.coerceIn(0, height)
        val seen = Box(x, y, game.right.coerceIn(x, width) - x, game.bottom.coerceIn(y, height) - y)
        return Placement(seen, seen).takeIf { seen.width > 0 && seen.height > 0 }
    }
    // Un côté arrondi au point près ne doit pas faire échouer la comparaison.
    val slack = game.width * 3.0 / width + 3
    return Placement(Box(0, 0, width, height), game).takeIf { abs(height.toDouble() * game.width / width - game.height) <= slack }
}

/** Les cases sont-elles restées en place ? Une case qui apparaît ou quelques points d'écart ne comptent pas comme un défilement. */
fun settled(before: List<Box>, now: List<Box>): Boolean {
    if (now.isEmpty()) return before.isEmpty()
    return now.count { box -> before.any { it.near(box) } } * 5 >= now.size * 4
}

/** Remet chaque case là où elle était si elle n'a bougé que d'un cheveu : les étiquettes ne tremblent pas. */
fun steady(box: Box, before: List<Box>): Box = before.firstOrNull { it.near(box) } ?: box

private fun Box.near(other: Box): Boolean {
    val slack = maxOf(2, width / 25)
    return abs(x - other.x) <= slack && abs(y - other.y) <= slack && abs(width - other.width) <= slack && abs(height - other.height) <= slack
}

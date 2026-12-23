package fr.shadeleo.petvalues

/** La fiche que le jeu affiche sous la souris : l'image du pet à gauche, son nom à droite. */
class PetCard(val picture: Box, val name: Box) {
    /** La fiche entière. */
    val whole get() = Box(picture.x - picture.width / 8, picture.y - picture.width / 8, name.right - picture.x + picture.width / 4, picture.height * 5 / 4)
}

/** Cherche la fiche : un cadre carré sombre et fin, sur un fond clair qui continue à droite. */
fun findCard(frame: Frame): PetCard? = flatRegions(frame).filter {
    val box = it.box
    maxOf(it.color.r, it.color.g, it.color.b) < 100 && box.width >= 50 && box.width.toDouble() / box.height in 0.93..1.07 &&
        it.count.toDouble() / (box.width * box.height) in 0.02..0.16
}.firstNotNullOfOrNull { region ->
    val box = region.box
    fun light(x: Int, y: Int) = frame.pixels[y * frame.width + x].let { minOf(it.r, it.g, it.b) >= 212 }
    // La fiche s'arrête au premier pixel sombre de la ligne vide au-dessus du nom.
    val y = box.y + box.height / 40
    var right = box.right + 3
    while (right < frame.width && right < box.right + box.width * 5 && light(right, y)) right++
    if (right - box.right < box.width) return@firstNotNullOfOrNull null
    val edge = box.width / 20
    PetCard(Box(box.x + edge, box.y + edge, box.width - 2 * edge, box.height - 2 * edge),
        Box(box.right + 3, box.y, right - box.right - 5, box.height * 52 / 100))
}

/**
 * Les pets et objets dont le nom peut être celui lu à l'écran. Un long nom passe sur deux lignes et seul
 * son début est lu : tous ceux qui commencent ainsi sont donc possibles. Une seule lettre mal lue est acceptée.
 */
fun PetDatabase.fromScreen(text: String): List<PetEntry> {
    fun simple(s: String) = s.lowercase().filter(Char::isLetterOrDigit)
    val read = simple(text)
    if (read.length < 3) return emptyList()
    for (name in listOf(read, read.removePrefix("mega").removePrefix("neon"))) {
        val found = pets.filter { simple(it.name).let { full -> full == name || name.length >= 5 && full.startsWith(name) } }
        if (found.isNotEmpty()) return found
    }
    return if (read.length < 7) emptyList() else pets.filter { oneLetterApart(simple(it.name), read) }
}

private fun oneLetterApart(a: String, b: String): Boolean {
    if (kotlin.math.abs(a.length - b.length) > 1) return false
    val start = a.commonPrefixWith(b).length
    val end = a.drop(start).commonSuffixWith(b.drop(start)).length
    return maxOf(a.length, b.length) - start - end <= 1
}

package fr.shadeleo.petvalues

/** Un contour à remplir ou à tracer. Les angles sont en degrés, dans le sens inverse des aiguilles, depuis la droite. */
interface Outline {
    fun move(x: Double, y: Double)
    fun line(x: Double, y: Double)
    fun quad(x1: Double, y1: Double, x: Double, y: Double)
    fun curve(x1: Double, y1: Double, x2: Double, y2: Double, x: Double, y: Double)
    fun close()
    /** Rectangle arrondi : [arc] est le diamètre des coins. */
    fun box(x: Double, y: Double, w: Double, h: Double, arc: Double = 0.0)
    fun arc(x: Double, y: Double, w: Double, h: Double, from: Double, extent: Double)
}

/** Ce que PC et Android savent dessiner. Tout le design passe par là : les deux apps ont donc exactement la même image. */
interface Pen {
    /** Ce qui est changé dans [draw] (place, taille, découpe, opacité) est remis comme avant ensuite. */
    fun keep(draw: () -> Unit)
    fun move(x: Double, y: Double)
    fun scale(x: Double, y: Double)
    fun turn(degrees: Double, x: Double, y: Double)
    fun clip(make: Outline.() -> Unit)
    fun fade(alpha: Double)
    fun fill(color: Int, make: Outline.() -> Unit)
    /** Dégradé de [top] (à la hauteur [from]) à [bottom] (à la hauteur [to]). */
    fun fill(top: Int, bottom: Int, from: Double, to: Double, make: Outline.() -> Unit)
    fun stroke(color: Int, width: Double, make: Outline.() -> Unit)
    fun measure(text: String, size: Double): Double
    /** Texte posé sur la ligne [y] depuis [x], cerné de [edge] sur [line] de large. [wide] et [tall] l'étirent. */
    fun text(text: String, x: Double, y: Double, size: Double, color: Int, edge: Int? = null, line: Double = 0.0, wide: Double = 1.0, tall: Double = 1.0)
}

/** Une couleur de bouton et celle de sa tranche, plus foncée, en dessous. */
data class Tint(val face: Int, val lip: Int)

private fun solid(rgb: Int) = rgb or (0xFF shl 24)
private fun tint(face: Int, lip: Int) = Tint(solid(face), solid(lip))

/** Couleurs du jeu : panneaux bleu ciel, cadres bleus, gros boutons brillants. */
object Skin {
    val White = solid(0xFFFFFF)
    val Sky = solid(0xC4F1FF)
    val Frame = solid(0x2AA9E0)
    val Deep = solid(0x1C74A6)
    val Ink = solid(0x2F3440)
    val Green = tint(0x4FCB5A, 0x2B9A40)
    val Red = tint(0xEE4057, 0xAE2238)
    val Orange = tint(0xFF9D2B, 0xD36C10)
    val Yellow = tint(0xFFCB3D, 0xCF9112)
    val Blue = tint(0x3DB8F0, 0x1C82B8)
    val Grey = tint(0xB9C4CE, 0x8794A1)
    /** Fichier de la police, le même sur PC et Android. */
    const val FONT = "/police/SourceSansPro-Bold.ttf"
}

fun mixed(a: Int, b: Int, part: Double): Int {
    fun of(shift: Int) = ((a shr shift and 0xFF) + ((b shr shift and 0xFF) - (a shr shift and 0xFF)) * part).toInt().coerceIn(0, 255) shl shift
    return (0xFF shl 24) or of(16) or of(8) or of(0)
}
fun mixed(a: Tint, b: Tint, part: Double) = Tint(mixed(a.face, b.face, part), mixed(a.lip, b.lip, part))
private fun glass(alpha: Int) = alpha shl 24 or 0xFFFFFF
private val BLACK = solid(0)

fun Pen.round(x: Double, y: Double, w: Double, h: Double, arc: Double, color: Int) = fill(color) { box(x, y, w, h, arc) }

/** Bouton en relief : une tranche foncée dessous, un reflet en haut. [down] : enfoncé. */
fun Pen.block(x: Double, y: Double, w: Double, h: Double, arc: Double, paint: Tint, down: Double = 0.0, light: Double = 0.0) {
    val lip = (h * 0.11).coerceIn(3.0, 6.0)
    val drop = lip * 0.75 * down
    round(x, y + lip, w, h - lip, arc, paint.lip)
    val face = mixed(paint.face, Skin.White, 0.2 * light)
    fill(mixed(face, Skin.White, 0.12), mixed(face, paint.lip, 0.18), y + drop, y + h - lip) { box(x, y + drop, w, h - lip, arc) }
    keep {
        clip { box(x, y + drop, w, h - lip, arc) }
        round(x + 3, y + drop + 2.5, w - 6, (h - lip) * 0.42, arc * 0.7, glass(60))
    }
}

/** Case blanche cerclée de bleu, comme celles du sac. */
fun Pen.cell(x: Double, y: Double, w: Double, h: Double, arc: Double, fill: Int = Skin.White, edge: Int = Skin.Frame, line: Double = 3.0) {
    round(x, y, w, h, arc, edge)
    round(x + line, y + line, w - 2 * line, h - 2 * line, arc - line * 1.6, fill)
}

/** Plaque penchée à rayures, derrière les fenêtres du jeu. */
fun Pen.slab(x: Double, y: Double, w: Double, h: Double, degrees: Double) = keep {
    turn(degrees, x + w / 2, y + h / 2)
    round(x, y, w, h, 26.0, Skin.Deep)
    clip { box(x, y, w, h, 26.0) }
    var at = x - h
    while (at < x + w) { val left = at; stroke(solid(0x17638F), 9.0) { move(left, y + h); line(left + h * 0.6, y) }; at += 24 }
}

/** Texte épais cerné de foncé, comme les titres du jeu. [side] : 0 à gauche, 1 au centre, 2 à droite. Renvoie sa largeur. */
fun Pen.sticker(value: String, x: Double, y: Double, size: Double, fill: Int, edge: Int?, side: Int, room: Double): Double {
    if (value.isEmpty()) return 0.0
    val fit = size * minOf(1.0, room / measure(value, size))
    val wide = measure(value, fit)
    text(value, x - wide * side / 2, y, fit, fill, edge, fit * 0.2)
    return wide
}

/** Icônes dessinées ici : elles ne dépendent d'aucune police. Chacune tient dans un carré de 24. */
enum class Icon(internal val draw: Pen.(Int) -> Unit) {
    POWER({ arc(it, 4.0, 5.0, 16.0, 120.0, 300.0); line(it, 12, 3, 12, 11) }),
    MINUS({ line(it, 6, 12, 18, 12) }),
    RELOAD({ arc(it, 4.0, 4.0, 16.0, 60.0, 290.0); shape(it, true, 15, 3, 21, 6, 16, 10) }),
    DOWNLOAD({ line(it, 12, 4, 12, 14); shape(it, false, 7, 10, 12, 15, 17, 10); shape(it, false, 4, 16, 4, 20, 20, 20, 20, 16) }),
    EDIT({ shape(it, false, 4, 20, 5, 15, 16, 4, 20, 8, 9, 19, 4, 20); line(it, 13, 7, 17, 11) }),
    CHECK({ shape(it, false, 4, 13, 10, 19, 20, 6) }),
    UNDO({ arc(it, 5.0, 6.0, 14.0, 150.0, -290.0); shape(it, true, 3, 4, 4, 11, 10, 8) }),
    CLOSE({ line(it, 6, 6, 18, 18); line(it, 18, 6, 6, 18) }),
    BANNER({ stroke(it, LINE) { box(3.0, 4.0, 18.0, 6.0, 4.0) }; line(it, 5, 15, 19, 15); line(it, 5, 19, 19, 19) }),
    PERSON({ oval(it, 7.5, 3.0, 9.0, 9.0); fill(it) { arc(3.5, 13.5, 17.0, 16.0, 0.0, 180.0); close() } }),
    PEOPLE({
        oval(it, 4.5, 5.0, 7.5, 7.5); fill(it) { arc(1.0, 14.0, 14.5, 14.0, 0.0, 180.0); close() }
        oval(it, 14.0, 4.0, 6.5, 6.5); fill(it) { arc(16.5, 12.5, 7.0, 17.0, 0.0, 180.0); close() }
    }),
    UP({ shape(it, true, 12, 4, 21, 19, 3, 19) }),
    DOWN({ shape(it, true, 12, 20, 21, 5, 3, 5) }),
    EQUAL({ line(it, 5, 9, 19, 9); line(it, 5, 15, 19, 15) }),
    WARNING({ shape(it, false, 12, 3, 22, 20, 2, 20, 12, 3); line(it, 12, 9, 12, 14); oval(it, 10.8, 15.8, 2.4, 2.4) }),
    PAW({ oval(it, 6.5, 11.0, 11.0, 9.5); for ((x, y) in listOf(2.5 to 8.5, 7.0 to 3.5, 12.6 to 3.5, 17.1 to 8.5)) oval(it, x, y, 4.4, 5.8) }),
    SHARK({
        fill(it) { move(4.0, 15.0); curve(8.0, 13.0, 9.0, 5.0, 17.0, 3.0); curve(14.5, 8.0, 16.0, 12.0, 20.0, 15.0); close() }
        stroke(it, LINE) { move(2.0, 19.5); curve(5.0, 17.0, 7.0, 17.0, 9.0, 19.0); curve(11.0, 21.0, 13.0, 21.0, 15.0, 19.0); curve(17.0, 17.0, 19.0, 17.0, 22.0, 19.5) }
    }),
    FROST({ color -> keep { repeat(6) { line(color, 12, 12, 12, 3); shape(color, false, 9, 4, 12, 7, 15, 4); turn(60.0, 12.0, 12.0) } } }),
}

private const val LINE = 2.2
private fun Pen.line(color: Int, x1: Int, y1: Int, x2: Int, y2: Int) = stroke(color, LINE) { move(x1.toDouble(), y1.toDouble()); line(x2.toDouble(), y2.toDouble()) }
private fun Pen.arc(color: Int, x: Double, y: Double, size: Double, from: Double, extent: Double) = stroke(color, LINE) { arc(x, y, size, size, from, extent) }
internal fun Pen.oval(color: Int, x: Double, y: Double, w: Double, h: Double) = fill(color) { arc(x, y, w, h, 0.0, 360.0); close() }
private fun Pen.shape(color: Int, full: Boolean, vararg points: Int) {
    val make: Outline.() -> Unit = {
        for (i in points.indices step 2) if (i == 0) move(points[0].toDouble(), points[1].toDouble()) else line(points[i].toDouble(), points[i + 1].toDouble())
        if (full) close()
    }
    if (full) fill(color, make)
    stroke(color, LINE, make)
}

fun Pen.icon(icon: Icon, x: Double, y: Double, size: Double, color: Int) = keep { move(x, y); scale(size / 24, size / 24); icon.draw(this, color) }

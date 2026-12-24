package fr.shadeleo.petvalues

import kotlin.math.abs
import kotlin.math.sin

// Tout ce que l'app montre, dessiné une seule fois pour PC et Android.

fun Verdict.tint() = when (this) {
    Verdict.WIN, Verdict.FAIR -> Skin.Green
    Verdict.LOSE -> Skin.Red
    Verdict.INCOMPLETE -> Skin.Yellow
}

fun Verdict.icon() = when (this) {
    Verdict.WIN -> Icon.UP
    Verdict.LOSE -> Icon.DOWN
    Verdict.FAIR -> Icon.EQUAL
    Verdict.INCOMPLETE -> null
}

/** « +25 », « −20 », ou « ? 1 » s'il reste un objet inconnu. */
fun TradeSummary.score(): String {
    val gain = balance ?: return if (unknown > 0) "? $unknown" else "…"
    if (verdict == Verdict.INCOMPLETE) return "…"
    return if (gain < 0) "−" + formatAmount(-gain) else "+" + formatAmount(gain)
}

// ---- Étiquettes posées sur les cases ----

/** Comme les raretés du jeu : jaune légendaire dès 10 Shark, violet épique dès 5, et du rouge (0) au vert (5) en dessous. */
fun valueTint(shark: Double): Tint {
    if (shark >= LEGENDARY) return GOLD
    if (shark >= EPIC) return shade(0xA64DFF, 0x6A22BD)
    val place = valueLevel(shark) * (STEPS.size - 1)
    val i = place.toInt().coerceAtMost(STEPS.size - 2)
    return mixed(STEPS[i], STEPS[i + 1], place - i)
}

private fun shade(face: Int, lip: Int) = Tint(OPAQUE or face, OPAQUE or lip)
/** Un objet que l'app n'a pas reconnu. */
val UNSURE = shade(0x9AA7B4, 0x5D6975)
private val GOLD = shade(0xFFC629, 0xD98A00)
private val STEPS = listOf(shade(0xE5364C, 0x9E1730), shade(0xF0611A, 0xA83A08), shade(0xE08A00, 0x9C5600), shade(0x6FAE12, 0x457508), shade(0x2FAE48, 0x177532))

/**
 * Étiquette d'une value : un petit bouton du jeu, dans la police du jeu. [narrow] : largeur d'une étiquette étroite.
 * Petite ou pleine largeur, jamais entre les deux : l'app sait ainsi où finit sa propre étiquette quand elle relit la case.
 */
fun Pen.label(w: Double, h: Double, value: String, paint: Tint, narrow: Double) {
    val size = h * 0.96
    val advance = measure(value, size)
    val natural = advance + h * 0.34
    val width = if (natural <= narrow) natural.coerceAtLeast(h * 0.9) else w
    val edge = tile(width, h, h * 0.42, paint)
    // Des chiffres resserrés restent hauts, donc lisibles, même dans peu de place.
    val fit = ((width - 2 * edge - h * 0.07) / advance).coerceAtMost(1.0)
    val tall = (fit / 0.72).coerceAtMost(1.0)
    val x = width / 2 - advance * fit / 2; val y = (h - edge) / 2 + size * 0.325 * tall
    // Sur le jaune, trop clair pour du blanc, les chiffres sont foncés.
    if (paint.face == GOLD.face) return text(value, x, y, size, OPAQUE or 0x4A2600, wide = fit, tall = tall)
    text(value, x, y + h * 0.035, size, paint.lip, paint.lip, h * 0.07, fit, tall) // ombre
    text(value, x, y, size, Skin.White, wide = fit, tall = tall)
}

/** Fond d'étiquette : bord foncé, tranche dessous, face claire et reflet, comme les boutons du jeu. Renvoie la largeur du bord. */
private fun Pen.tile(w: Double, h: Double, arc: Double, paint: Tint): Double {
    val edge = (h * 0.06).coerceAtLeast(1.0)
    val lip = h * 0.09
    round(0.0, 0.0, w, h, arc, OPAQUE or LABEL_EDGE)
    round(edge, edge, w - 2 * edge, h - 2 * edge, arc - edge, paint.lip)
    val high = h - 2 * edge - lip
    fill(mixed(paint.face, Skin.White, 0.16), paint.face, edge, edge + high) { box(edge, edge, w - 2 * edge, high, arc - edge) }
    keep {
        clip { box(edge, edge, w - 2 * edge, high, arc - edge) }
        round(edge * 2, edge * 1.8, w - 4 * edge, high * 0.4, arc * 0.6, 0x38FFFFFF)
    }
    return edge
}

/** Étapes d'un tour de roue, et durée de chacune en millisecondes. */
const val TURNS = 10
const val TURN = 80

/** Sans value : une roue qui tourne ([turn] : son étape), ou une croix si l'objet est reconnu mais ne vaut rien de connu. */
fun Pen.mark(h: Double, turn: Int?) {
    val edge = tile(h, h, h * 0.42, if (turn == null) shade(0x9AA7B4, 0x5D6975) else shade(0x3DB8F0, 0x14658F))
    val x = h / 2; val y = (h - edge) / 2
    val line = h * 0.13
    if (turn == null) {
        val r = h * 0.16
        stroke(Skin.White, line) { move(x - r, y - r); line(x + r, y + r); move(x - r, y + r); line(x + r, y - r) }
    } else {
        val r = h * 0.23
        stroke(0x50FFFFFF, line) { arc(x - r, y - r, 2 * r, 2 * r, 0.0, 360.0) }
        stroke(Skin.White, line) { arc(x - r, y - r, 2 * r, 2 * r, 90.0 - turn * 360.0 / TURNS, -110.0) }
    }
}

/** Le panneau entier du trade, calculé depuis ses deux grilles. */
fun tradePanel(grids: Box): Box {
    val side = grids.width * 34 / 1000
    val top = grids.width * 66 / 1000
    return Box(grids.x - side, grids.y - top, grids.width + 2 * side, grids.height + top + grids.width * 12 / 100)
}

fun Pen.tradeFrame(panel: Box, color: Int) {
    val line = panel.width * 0.009
    stroke(color, line) { box(panel.x + line / 2, panel.y + line / 2, panel.width - line, panel.height - line, line * 4) }
}

/** Pendant un trade : bordure verte si tu peux ajouter ce pet sans perdre, jaune si tu perds un peu, rouge sinon. */
fun Pen.slotBorder(slot: Box, color: Int) {
    val line = (slot.width / 25 / 2 * 2).coerceAtLeast(2).toDouble()
    stroke(color, line) { box(slot.x + line / 2, slot.y + line / 2, slot.width - line, slot.height - line, slot.width * 0.12) }
}

/** Contour du trade : vert si tu ne perds rien, rouge si tu perds, jaune tant qu'un objet est inconnu. */
fun frameColor(verdict: Verdict): Int = OPAQUE or when (verdict) {
    Verdict.WIN, Verdict.FAIR -> FITS_COLOR
    Verdict.LOSE -> TOO_MUCH_COLOR
    Verdict.INCOMPLETE -> 0xFFCB3D
}

fun Fit.border(): Int = OPAQUE or when (this) { Fit.GOOD -> FITS_COLOR; Fit.CLOSE -> CLOSE_COLOR; Fit.BAD -> TOO_MUCH_COLOR }

internal const val OPAQUE = 0xFF shl 24

// ---- Pop-up ----

/** Taille du panneau ouvert, et hauteur de sa partie centrale, repliée quand il n'y a rien à montrer. */
const val WIDE = 304
const val TALL = 256
const val CARD = 122
const val BUBBLE = 64

/** Les boutons du pop-up et leur place dans le panneau ouvert. [low] : rangée du bas, qui remonte quand le panneau se replie. */
enum class PopupKey(val place: Box, val icon: Icon?, val off: Tint, val lit: Tint = Skin.Green, val low: Boolean = true) {
    TOGGLE(Box(20, 17, 38, 38), Icon.POWER, Skin.Grey, low = false),
    COLLAPSE(Box(202, 17, 38, 38), Icon.MINUS, Skin.Blue, low = false),
    QUIT(Box(246, 17, 38, 38), Icon.CLOSE, Skin.Red, low = false),
    SYSTEM(Box(20, 192, 88, 42), null, Skin.Blue),
    BANNER(Box(116, 192, 39, 42), Icon.BANNER, Skin.Grey),
    RELOAD(Box(159, 192, 39, 42), Icon.RELOAD, Skin.Blue),
    EDIT(Box(202, 192, 39, 42), Icon.EDIT, Skin.Orange, Skin.Yellow),
    DOWNLOAD(Box(245, 192, 39, 42), Icon.DOWNLOAD, Skin.Blue),
}

/** Gros bouton en relief avec une icône. [press], [glow] : enfoncé, survolé, de 0 à 1. */
fun Pen.iconButton(w: Double, h: Double, icon: Icon, paint: Tint, press: Double = 0.0, glow: Double = 0.0) {
    block(0.0, 0.0, w, h, 14.0, paint, press, glow)
    val size = h * (0.54 + 0.05 * glow - 0.03 * press)
    val y = (h - 4 - size) / 2 + 3 * press
    icon(icon, (w - size) / 2, y + 1.5, size, paint.lip) // ombre de l'icône
    icon(icon, (w - size) / 2, y, size, Skin.White)
}

/** Un seul bouton : la pastille glisse du requin (Shark, [at] = 0) au flocon (Frost, [at] = 1). */
fun Pen.systemSwitch(w: Double, h: Double, at: Double, light: Double = 0.0) {
    val shark = shade(0x2C7FD0, 0x1C5794); val frost = shade(0x86DDF8, 0x3BA3CC)
    block(0.0, 0.0, w, h, h, mixed(shark, frost, at), light = light)
    val inner = h - 5
    val icon = inner * 0.56
    icon(Icon.SHARK, inner / 2 - icon / 2, inner / 2 - icon / 2, icon, 0xBEFFFFFF.toInt())
    icon(Icon.FROST, w - inner / 2 - icon / 2, inner / 2 - icon / 2, icon, 0xDCFFFFFF.toInt())
    val knob = inner - 6
    val x = 3 + (w - inner) * at
    oval(0x2D000000, x, 5.0, knob, knob)
    oval(Skin.White, x, 3.0, knob, knob)
    // L'icône tourne pendant le passage, et change à mi-chemin.
    keep {
        turn(at * 360, x + knob / 2, 3 + knob / 2)
        val size = knob * 0.66
        icon(if (at < 0.5) Icon.SHARK else Icon.FROST, x + (knob - size) / 2, 3 + (knob - size) / 2, size, if (at < 0.5) shark.face else OPAQUE or 0x2BA6D6)
    }
}

/** La bulle du pop-up réduit. [verdict] : résultat du trade en cours. */
fun Pen.bubble(enabled: Boolean, verdict: Verdict?) {
    val paint = if (!enabled) Skin.Grey else verdict?.tint() ?: Skin.Blue
    val size = BUBBLE - 4.0
    oval(paint.lip, 2.0, 4.0, size, size - 2)
    oval(Skin.White, 2.0, 1.0, size, size - 2)
    oval(paint.face, 6.0, 5.0, size - 8, size - 10)
    oval(0x3CFFFFFF, 12.0, 7.0, size - 20, size * 0.4)
    val icon = if (!enabled) Icon.POWER else if (verdict == null) Icon.PAW else verdict.icon()
    if (icon == null) { sticker("?", BUBBLE / 2.0, BUBBLE / 2 + 10.0, 34.0, Skin.White, paint.lip, 1, 40.0); return }
    icon(icon, BUBBLE / 2 - 15.0, BUBBLE / 2 - 15.0, 30.0, paint.lip)
    icon(icon, BUBBLE / 2 - 15.0, BUBBLE / 2 - 17.0, 30.0, Skin.White)
}

/**
 * Le panneau, sans ses boutons. [unfold] : part visible de [trade], de 0 à 1. [bounce] : rebond des chiffres.
 * [message] remplace le titre un instant.
 */
fun Pen.panel(height: Double, message: String?, trade: TradeSummary?, unfold: Double, bounce: Double = 0.0) {
    val width = WIDE.toDouble()
    slab(7.0, 15.0, width - 14, height - 30, -4.0)
    round(8.0, 8.0, width - 16, height - 16, 30.0, Skin.White)
    round(11.0, 11.0, width - 22, height - 22, 25.0, Skin.Sky)
    // En-tête bleu, comme le haut du sac.
    keep {
        clip { box(11.0, 11.0, width - 22, height - 22, 25.0) }
        fill(Skin.Frame) { box(0.0, 0.0, width, 60.0) }
        for (x in 0..WIDE step 26) oval(0x28FFFFFF, x.toDouble(), if (x / 26 % 2 == 0) 18.0 else 38.0, 9.0, 9.0)
    }
    if (message != null) sticker(message, 66.0, 41.0, 17.0, Skin.White, Skin.Deep, 0, 128.0)
    else {
        icon(Icon.PAW, 70.0, 23.0, 24.0, Skin.White)
        sticker("Values", 102.0, 43.0, 25.0, Skin.White, Skin.Deep, 0, 92.0)
    }
    if (unfold > 0 && trade != null) keep {
        clip { box(0.0, 64.0, width, 120 * unfold) }
        fade(unfold.coerceIn(0.0, 1.0))
        card(20.0, 68.0, trade, 1 + 0.16 * abs(sin(bounce * Math.PI)))
    }
}

/** Au centre du panneau : les deux totaux du trade et son résultat. */
private fun Pen.card(x: Double, y: Double, trade: TradeSummary, grow: Double) {
    cell(x, y, 264.0, 114.0, 26.0)
    for ((side, text) in listOf(0 to trade.mine, 1 to trade.theirs)) {
        val left = x + 10 + side * 126
        round(left, y + 10, 118.0, 42.0, 18.0, Skin.Sky)
        icon(if (side == 0) Icon.PERSON else Icon.PEOPLE, left + 8, y + 20, 22.0, Skin.Frame)
        sticker(text, left + 74, y + 39.5, 25 * grow, Skin.Ink, null, 1, 76.0)
    }
    block(x + 32, y + 58, 200.0, 46.0, 20.0, trade.verdict.tint())
    result(trade, x + 132, y + 89, 29.0, 176.0)
}

/** Flèche et écart, en blanc sur le bouton de couleur. */
private fun Pen.result(summary: TradeSummary, middle: Double, line: Double, size: Double, room: Double) {
    val score = summary.score()
    val icon = summary.verdict.icon()
    val lip = summary.verdict.tint().lip
    val mark = if (icon == null) 0.0 else size * 0.86
    val space = if (icon == null) 0.0 else size * 0.3
    val wide = minOf(room - mark - space, measure(score, size))
    val start = middle - (wide + mark + space) / 2
    if (icon != null) {
        icon(icon, start, line - size * 0.76 + 1.5, mark, lip)
        icon(icon, start, line - size * 0.76, mark, Skin.White)
    }
    sticker(score, start + mark + space, line, size, Skin.White, lip, 0, room - mark - space)
}

// ---- Bandeau au-dessus du trade ----

const val BANNER_WIDTH = 600.0
private const val FULL = 92.0
private const val SMALL = 56.0

/**
 * Place du bandeau, au-dessus du panneau de trade et de ses pseudos, sans jamais toucher les cases.
 * [bag] : le sac ouvert par-dessus, qu'il évite aussi. Tout est dans les mêmes unités. Null s'il n'y a pas la place.
 */
fun bannerPlace(trade: Box, screen: Box, bag: Box? = null): Box? {
    val unit = trade.width / BANNER_WIDTH
    // Le haut du sac dépasse un peu de son panneau (titre, bouton fermer).
    val limit = minOf(trade.y - 4 * unit, if (bag == null) Double.MAX_VALUE else bag.y - bag.width * 0.03)
    val height = listOf(FULL, SMALL).map { it * unit }.firstOrNull { screen.y + it <= limit } ?: return null
    // 8,5 % de la largeur : hauteur du bord du panneau, avec les pseudos et notre contour.
    val y = maxOf(screen.y.toDouble(), trade.y - trade.width * 0.085 - height)
    return Box(trade.x, Math.round(minOf(y, limit - height)).toInt(), trade.width, Math.round(height).toInt())
}

/**
 * Le bandeau sur téléphone et tablette. Le trade y prend presque tout l'écran : si le haut est trop court, le bandeau se met dessous,
 * puis rétrécit, puis passe sur la ligne des pseudos. Il ne couvre ni les cases, ni les boutons du trade, ni le sac ([bag]).
 */
fun phoneBanner(trade: Box, screen: Box, bag: Box? = null): Box? {
    val unit = trade.width / BANNER_WIDTH
    val gap = screen.height / 100.0
    // Bords de la fenêtre du trade, mesurés en jeu sur téléphone : pseudos au-dessus, boutons Accepter et Refuser en dessous.
    val roof = minOf(trade.y - trade.width * 0.085, if (bag == null) Double.MAX_VALUE else bag.y - bag.width * 0.05)
    val floor = maxOf(trade.bottom + trade.width * 0.155, bag?.bottom?.toDouble() ?: 0.0)
    fun place(height: Double, scale: Double, y: Double): Box {
        val width = trade.width * scale
        return Box(Math.round(trade.x + (trade.width - width) / 2).toInt(), Math.round(y).toInt(), Math.round(width).toInt(), Math.round(height * unit * scale).toInt())
    }
    val above = roof - gap - (screen.y + gap); val below = screen.bottom - gap - (floor + gap)
    if (above >= FULL * unit) return place(FULL, 1.0, roof - gap - FULL * unit)
    if (below >= FULL * unit) return place(FULL, 1.0, floor + gap)
    fun fit(room: Double) = (room / (SMALL * unit)).coerceAtMost(1.0)
    // À peu près pareil des deux côtés : dessous, car le haut porte les boutons de Roblox et l'argent du joueur.
    if (fit(below) >= 0.62 && fit(below) >= fit(above) - 0.1) return place(SMALL, fit(below), floor + gap)
    if (fit(above) >= 0.62) return place(SMALL, fit(above), roof - gap - SMALL * unit * fit(above))
    if (bag != null) return null
    val line = fit(trade.y - screen.y - 4 * unit).coerceAtMost(0.85)
    return if (line >= 0.45) place(SMALL, line, trade.y - 3 * unit - SMALL * unit * line) else null
}

fun Pen.banner(width: Double, height: Double, summary: TradeSummary, alert: String?, system: ValueSystem, tint: Tint? = null) = keep {
    scale(width / BANNER_WIDTH, width / BANNER_WIDTH)
    val tall = height / (width / BANNER_WIDTH) > (FULL + SMALL) / 2
    val bottom = if (tall) FULL else SMALL
    val middle = BANNER_WIDTH / 2
    round(0.0, 3.0, BANNER_WIDTH, bottom - 3, 34.0, Skin.Deep)
    round(0.0, 0.0, BANNER_WIDTH, bottom - 4, 34.0, Skin.Frame)
    round(5.0, 5.0, BANNER_WIDTH - 10, bottom - 14, 26.0, Skin.Sky)

    // Toi à gauche, l'autre à droite, comme dans le jeu. Chaque total est dans sa case blanche.
    val top = if (tall) 11.0 else 9.0
    val tile = if (tall) 46.0 else 34.0
    val unit = if (system == ValueSystem.SHARK) Icon.SHARK else Icon.FROST
    for ((side, text) in listOf(0 to summary.mine, 1 to summary.theirs)) {
        val x = if (side == 0) 12.0 else BANNER_WIDTH - 12 - 192
        cell(x, top, 192.0, tile, 20.0, line = 2.5)
        val who = tile - 12
        val badge = if (side == 0) x + 7 else x + 192 - 7 - who
        oval(if (side == 0) Skin.Frame else Skin.Orange.face, badge, top + 6, who, who)
        icon(if (side == 0) Icon.PERSON else Icon.PEOPLE, badge + who * 0.2, top + 6 + who * 0.18, who * 0.6, Skin.White)
        val size = if (tall) 35.0 else 28.0
        val room = 192 - who - 22 - 28.0
        val wide = minOf(room, measure(text, size))
        val center = if (side == 0) x + who + 7 + (192 - who - 7) / 2 else x + (192 - who - 7) / 2
        icon(unit, center - (wide + 26) / 2, top + tile / 2 - 10, 20.0, Skin.Frame)
        sticker(text, center - (wide + 26) / 2 + 26, top + tile / 2 + size * 0.325, size, Skin.Ink, null, 0, room)
    }

    val small = !tall && alert != null
    block(middle - 90, if (tall) 8.0 else 7.0, 180.0, if (tall) 54.0 else 38.0, 22.0, if (small) Skin.Yellow else tint ?: summary.verdict.tint())
    if (small) {
        icon(Icon.WARNING, middle - 82, 14.0, 20.0, Skin.Ink)
        sticker("Pet retiré !", middle - 54, 31.0, 23.0, Skin.Ink, null, 0, 136.0)
    } else result(summary, middle, if (tall) 43.5 else 33.0, if (tall) 36.0 else 28.0, 164.0)
    if (!tall) return@keep
    if (alert != null) {
        block(50.0, 60.0, BANNER_WIDTH - 100, 27.0, 18.0, Skin.Yellow)
        icon(Icon.WARNING, 62.0, 63.0, 18.0, Skin.Ink)
        sticker(alert, middle + 8, 77.5, 17.0, Skin.Ink, null, 1, BANNER_WIDTH - 180)
        return@keep
    }
    // Tir à la corde : bleu pour ton offre, orange pour la sienne, le repère montre l'équilibre.
    val y = 65.0; val h = 12.0; val left = 14.0; val long = BANNER_WIDTH - 28
    round(left, y, long, h, h, Skin.White)
    summary.share?.let { share ->
        keep {
            clip { box(left + 2, y + 2, long - 4, h - 4, h - 4) }
            fill(Skin.Orange.face) { box(left, y, long, h) }
            fill(Skin.Frame) { box(left, y, long * share, h) }
            fill(0x50FFFFFF) { box(left, y + 2, long, 3.0) }
        }
    }
    round(middle - 3.5, y - 2, 7.0, h + 4, 5.0, Skin.Ink)
    round(middle - 1.5, y, 3.0, h, 3.0, Skin.White)
}

// ---- Correction d'un pet ----

const val EDIT_WIDE = 400
const val EDIT_TALL = 184

/** Fond de la fenêtre de correction. L'image du pet se pose dans la case, en 22, 22, sur 100 de côté. */
fun Pen.editCard(badges: Badges?, system: ValueSystem, picture: () -> Unit) {
    round(0.0, 0.0, EDIT_WIDE.toDouble(), EDIT_TALL.toDouble(), 34.0, Skin.White)
    round(4.0, 4.0, EDIT_WIDE - 8.0, EDIT_TALL - 8.0, 27.0, Skin.Sky)
    cell(16.0, 16.0, 112.0, 112.0, 24.0)
    picture()
    icon(if (system == ValueSystem.SHARK) Icon.SHARK else Icon.FROST, 144.0, 77.0, 26.0, Skin.Frame)
    // Les pastilles du jeu : M violet, N vert, F bleu, R rose.
    val letters = listOfNotNull(
        when (badges?.growth) { Growth.MEGA -> "M" to 0x7A3FF2; Growth.NEON -> "N" to 0x5FA82B; else -> null },
        ("F" to 0x2F8FD0).takeIf { badges?.fly == true }, ("R" to 0xE0367F).takeIf { badges?.ride == true },
    )
    letters.forEachIndexed { i, (letter, color) ->
        oval(OPAQUE or color, 20.0 + i * 27, 138.0, 22.0, 22.0)
        sticker(letter, 31.0 + i * 27, 154.5, 17.0, Skin.White, null, 1, 18.0)
    }
}

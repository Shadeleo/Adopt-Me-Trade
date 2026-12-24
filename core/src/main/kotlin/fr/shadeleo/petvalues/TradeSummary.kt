package fr.shadeleo.petvalues

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/** Tout ce que montre le bandeau au-dessus du trade. [share] : part de ton offre dans le total, pour la barre. */
data class TradeSummary(
    val verdict: Verdict, val title: String, val gap: String,
    val mine: String, val theirs: String, val other: String, val hint: String, val share: Double?,
    /** Ce que tu gagnes (ou perds, si négatif) ; null si un objet est inconnu. */
    val balance: Double? = null,
    val unknown: Int = 0,
    val mineTotal: Double = 0.0, val theirTotal: Double = 0.0,
)

/** Ce que donnerait l'ajout d'un pet : tu ne perds rien, tu perds un peu, ou tu perds trop. */
enum class Fit { GOOD, CLOSE, BAD }

/** [left] : value que tu peux encore ajouter sans perdre (négatif si tu perds déjà). [slack] : petite perte acceptable. */
data class Room(val left: Double, val slack: Double) {
    fun of(value: Double) = when {
        value <= left + 1e-9 -> Fit.GOOD
        value <= left + slack + 1e-9 -> Fit.CLOSE
        else -> Fit.BAD
    }
}

/**
 * Null si on ne peut rien conseiller : rien n'est posé, ou un de tes objets est inconnu et le reste ne suffit pas
 * à te faire perdre. Un objet inconnu chez l'autre compte pour zéro : le conseil reste prudent.
 */
fun Reading.room(): Room? {
    if (trade == null || labels.isEmpty()) return null
    val (mine, theirs) = labels.partition { it.mine == true }
    val given = mine.sumOf { it.value ?: 0.0 }
    val offered = theirs.sumOf { it.value ?: 0.0 }
    if (mine.any { it.value == null } && given <= offered) return null
    return Room(offered - given, offered * 0.10)
}

/** Certain que tu perds : un objet inconnu de ton côté ne peut qu'aggraver, un inconnu en face pourrait tout changer. */
val Reading.losing: Boolean get() {
    if (trade == null) return false
    if (trade.verdict == Verdict.LOSE) return true
    val (mine, theirs) = labels.partition { it.mine == true }
    return theirs.none { it.value == null } && mine.sumOf { it.value ?: 0.0 } * 0.95 > theirs.sumOf { it.value ?: 0.0 }
}

/** Couleur de la bordure d'une case. Dans le trade : rouge sur tes pets si tu perds. Dans le sac : ce que donnerait l'ajout de ce pet. */
fun Reading.fit(slot: SlotValue, room: Room?): Fit? =
    if (trade != null) Fit.BAD.takeIf { slot.mine == true && losing } else slot.value?.let { room?.of(it) }

/** Retient le trade en cours pendant que le sac est ouvert pour choisir un pet. */
class TradeMemory {
    @Volatile private var trade: Reading? = null
    val waiting get() = trade != null
    /** Depuis quand ni trade ni sac ne sont à l'écran. Un écran immobile n'envoie aucune lecture : ce silence ne compte pas. */
    private var goneAt: Long? = null
    private var blurredAt: Long? = null
    private var beside: Reading? = null

    /** Le trade en attente si [reading] est un sac ouvert depuis un trade, sinon null. */
    fun update(reading: Reading?, now: Long): Reading? {
        if (now - (goneAt ?: now) > GAP) { trade = null; blurredAt = null; beside = null }
        goneAt = if (reading == null) goneAt ?: now else null
        if (reading == null) return null
        if (reading.trade != null) {
            beside = null
            val before = trade
            when {
                reading.settling -> {}
                // Le sac qui s'ouvre cache le trade un instant : ces « ? » ne remplacent pas des values déjà lues.
                before != null && reading.blurs(before) && now - (blurredAt ?: now.also { blurredAt = it }) < HIDING -> {}
                else -> { trade = reading; blurredAt = null }
            }
            return null
        }
        val before = trade ?: return null
        blurredAt = null
        // Trade encore visible à côté du sac : repris seulement s'il est entier, au même endroit, et lu deux fois pareil.
        val next = reading.behind
        if (next != null && next !== beside) {
            val sure = next.labels.none { it.value == null } && near(next.area, before.area)
            if (sure && beside?.offers() == next.offers()) trade = next
            beside = next.takeIf { sure }
        }
        return trade
    }

    private fun Reading.offers() = labels.map { listOf(it.id ?: it.pet, it.badges, it.mine, it.value) }
    private fun near(a: Box, b: Box) = (b.width / 40).let { gap -> abs(a.x - b.x) <= gap && abs(a.y - b.y) <= gap && abs(a.width - b.width) <= gap }

    /** Vrai si des pets connus de [before] sont devenus illisibles. Un pet simplement retiré ne compte pas. */
    private fun Reading.blurs(before: Reading): Boolean {
        if (labels.isEmpty()) return before.labels.isNotEmpty()
        return labels.count { it.value == null } > before.labels.count { it.value == null } &&
            before.labels.any { old -> old.value != null && labels.none { it.value != null && abs(it.box.x - old.box.x) < 9 && abs(it.box.y - old.box.y) < 9 } }
    }

    companion object {
        /** Temps laissé au jeu pour passer du trade au sac, et l'inverse. */
        const val GAP = 2_500L
        /** Temps pendant lequel un trade devenu illisible est sans doute caché par le sac qui s'ouvre. */
        const val HIDING = 1_500L
    }
}

/** Un objet du trade cherché plus de deux secondes sans succès montre « ? » : la roue veut dire « ça charge », rien d'autre. */
class Searching {
    private var since = mapOf<Box, Long>()

    fun update(reading: Reading?, now: Long): Reading? {
        if (reading?.trade == null) { since = emptyMap(); return reading }
        since = reading.labels.filter { it.searching }.associate { slot ->
            slot.box to (since.entries.firstOrNull { (box, _) -> abs(box.x - slot.box.x) < 9 && abs(box.y - slot.box.y) < 9 }?.value ?: now)
        }
        if (since.isEmpty()) return reading
        return reading.copy(labels = reading.labels.map { slot -> if (since[slot.box]?.let { now - it >= LONG } == true) slot.copy(unsure = true) else slot })
    }

    companion object { const val LONG = 2_000L }
}

/**
 * Où poser le bandeau. Il reste au-dessus du trade, même quand le sac est ouvert, et ne descend jamais dedans
 * si le haut du trade est caché un instant.
 */
class BannerSpot {
    /** [bag] : le sac ouvert, que le bandeau ne doit pas couvrir non plus. */
    data class Spot(val trade: Box, val bag: Box?)
    private var trade: Box? = null

    fun update(reading: Reading, waiting: Reading?): Spot {
        val seen = (waiting ?: reading).area
        val before = trade
        // Même largeur, mais un haut plus bas : c'est le même trade, à moitié caché.
        val cut = before != null && abs(seen.x - before.x) <= before.width / 40 && abs(seen.width - before.width) <= before.width / 40 &&
            seen.y > before.y && seen.bottom <= before.bottom + before.width / 40
        val place = if (cut) before else seen
        trade = place
        return Spot(place, reading.area.takeIf { waiting != null })
    }

    fun reset() { trade = null }
}

fun Reading.summary(system: ValueSystem): TradeSummary? {
    val result = trade ?: return null
    val (mine, theirs) = labels.partition { it.mine == true }
    val a = mine.sumOf { it.value ?: 0.0 }
    val b = theirs.sumOf { it.value ?: 0.0 }
    val unknown = labels.count { it.value == null }
    val gap = abs(a - b)
    val sure = unknown == 0
    // Un pet inconnu ne peut qu'ajouter de la value à ton côté : la perte est alors certaine.
    val losing = !sure && theirs.none { it.value == null } && a * 0.95 > b
    return TradeSummary(
        verdict = result.verdict,
        title = when (result.verdict) {
            Verdict.WIN -> "Tu gagnes"
            Verdict.FAIR -> "Équitable"
            Verdict.LOSE -> "Tu perds"
            Verdict.INCOMPLETE -> if (labels.isEmpty()) "En attente" else "Incomplet"
        },
        gap = when (result.verdict) {
            Verdict.INCOMPLETE -> ""
            Verdict.FAIR -> if (gap < 1e-9) "Pareil des deux côtés" else "${formatAmount(gap)} d'écart"
            else -> formatAmount(gap) + if (a > 0 && b > 0) " (${(gap / max(a, b) * 100).roundToInt()} %)" else ""
        },
        mine = total(mine),
        theirs = total(theirs),
        other = if (!sure || labels.isEmpty()) "" else {
            val (name, factor) = if (system == ValueSystem.SHARK) "Frost" to 1 / SHARK_PER_FROST else "Shark" to SHARK_PER_FROST
            "$name : ${formatAmount(a * factor)} contre ${formatAmount(b * factor)}"
        },
        hint = when {
            labels.isEmpty() -> "Les values arrivent dès qu'un pet est posé"
            losing && theirs.isNotEmpty() -> "Tu donnes déjà au moins ${formatAmount(gap)} de trop"
            theirs.isEmpty() -> "L'autre n'a encore rien mis"
            mine.isEmpty() -> "Tu n'as encore rien mis"
            !sure -> if (unknown == 1) "1 objet sans value connue" else "$unknown objets sans value connue"
            result.verdict == Verdict.LOSE -> "Demande ${formatAmount(gap)} de plus"
            else -> ""
        },
        share = if (sure && a + b > 0) a / (a + b) else null,
        balance = if (sure) b - a else null,
        unknown = unknown, mineTotal = a, theirTotal = b,
    )
}

/** Une étape entre deux résultats : les nombres défilent et la barre glisse. À l'arrivée, c'est exactement [next]. */
fun TradeSummary.toward(next: TradeSummary, part: Double): TradeSummary {
    if (part >= 1) return next
    fun between(a: Double, b: Double) = a + (b - a) * part
    fun amount(a: Double, b: Double, text: String) = if (a == b || '?' in text) text else formatAmount(Math.round(between(a, b) * 100) / 100.0)
    return next.copy(
        mine = amount(mineTotal, next.mineTotal, next.mine), theirs = amount(theirTotal, next.theirTotal, next.theirs),
        balance = next.balance?.let { end -> balance?.let { Math.round(between(it, end) * 100) / 100.0 } ?: end },
        share = next.share?.let { end -> between(share ?: 0.5, end) },
    )
}

private fun total(slots: List<SlotValue>): String {
    val known = slots.filter { it.value != null }
    if (known.size == slots.size) return formatAmount(known.sumOf { it.value!! })
    return if (known.isEmpty()) "?" else "${formatAmount(known.sumOf { it.value!! })} + ?"
}

fun variantName(badges: Badges): String = listOfNotNull(
    when (badges.growth) { Growth.NEON -> "Neon"; Growth.MEGA -> "Mega"; Growth.NORMAL -> null },
    "Fly".takeIf { badges.fly }, "Ride".takeIf { badges.ride },
).joinToString(" ")

/**
 * Prévient si l'autre joueur retire ou échange un pet : c'est l'arnaque la plus courante.
 * Une offre ne compte que si elle est restée identique un moment, pour ignorer une lecture ratée.
 */
class TradeWatch {
    private var offer: List<String?>? = null
    private var pending: List<String?>? = null
    private var since = 0L
    private var alert: String? = null
    private var until = 0L

    fun update(reading: Reading?, now: Long): String? {
        if (reading?.trade == null) {
            offer = null; pending = null; alert = null
            return null
        }
        val seen = reading.labels.filter { it.mine == false }
            .map { slot -> slot.pet?.let { "$it ${variantName(slot.badges ?: Badges())}".trim() } }.sortedBy { it.orEmpty() }
        if (seen != pending) { pending = seen; since = now }
        if (now - since >= SETTLED && seen != offer) {
            val gone = offer.orEmpty().filterNotNull().toMutableList().apply { seen.forEach { remove(it) } }
            // Un objet illisible peut être le pet qui semble manquer : on ne prévient que si le compte baisse.
            val certain = null !in seen || seen.size < offer.orEmpty().size
            if (gone.isNotEmpty() && certain) {
                alert = if (gone.size == 1) "L'autre a retiré ${gone[0]}" else "L'autre a retiré ${gone.size} pets"
                until = now + SHOWN
            }
            offer = seen
        }
        if (now >= until) alert = null
        return alert
    }

    companion object {
        const val SETTLED = 500L
        const val SHOWN = 12_000L
    }
}

/** De 0 (rouge) à 1 (vert, dès 5 Shark). La plupart des pets valent moins de 1 : la racine étale leurs couleurs. */
fun valueLevel(shark: Double): Double = kotlin.math.sqrt((shark / EPIC).coerceIn(0.0, 1.0))

/** À partir de ces values, les couleurs des raretés du jeu : violet épique, puis jaune légendaire. */
const val EPIC = 5.0
const val LEGENDARY = 10.0

package fr.shadeleo.petvalues

/** Images de référence des pets. Un même pet peut en avoir plusieurs. */
class PetLibrary(private val references: List<Pair<String, Fingerprint>>, private val confirmed: List<KnownPet> = emptyList()) {
    /** Le pet que le joueur a choisi lui-même pour cette image exacte. */
    fun confirmed(print: Fingerprint): KnownPet? = confirmed.minByOrNull { it.print.distance(print) }?.takeIf { it.print.distance(print) <= SAME }

    /** Identifiant du pet, ou null si aucun ne ressemble assez ou si deux pets se ressemblent trop. */
    fun identify(print: Fingerprint): String? {
        val best = references.groupBy({ it.first }, { print.distance(it.second) })
            .map { (id, distances) -> id to distances.min() }
            .sortedBy { it.second }
        val first = best.firstOrNull() ?: return null
        val second = best.getOrNull(1)
        if (first.second > MAX_DISTANCE) return null
        if (second != null && second.second - first.second < MIN_GAP) return null
        return first.first
    }

    /** Vrai si cette image exacte est déjà connue. */
    fun knows(print: Fingerprint) = references.any { it.second.distance(print) <= SAME } || confirmed(print) != null

    companion object {
        /** Même image du jeu, à la capture près. */
        const val SAME = 10.0
        // Mesuré sur les captures de test : même pet <= 33, pets différents >= 44.
        private const val MAX_DISTANCE = 36.0
        private const val MIN_GAP = 8.0
    }
}

/**
 * [print] et [badges] servent à apprendre un pet inconnu. [mine] : ton côté du trade, null hors d'un trade.
 * [shark] : value Shark quel que soit l'affichage choisi, pour la couleur.
 */
data class SlotValue(
    val box: Box, val value: Double?, val print: Fingerprint?, val badges: Badges?,
    val pet: String? = null, val mine: Boolean? = null, val shark: Double? = null, val id: String? = null,
    /** Cherché assez longtemps sans être reconnu : on montre « ? » au lieu d'une roue sans fin. */
    val unsure: Boolean = false,
)

/**
 * Place de l'étiquette : en bas à gauche, entre le cadenas du jeu (en haut) et les badges (à droite).
 * Elle reste dans la partie que la lecture des badges et des images ignore : l'app ne se relit jamais elle-même.
 */
fun labelZone(slot: Box, narrow: Boolean = false) =
    Box(slot.x + slot.width / 40, slot.y + slot.height * 69 / 100, slot.width * (if (narrow) 28 else 37) / 100, slot.height * 28 / 100)

/** Trois pastilles (M ou N, F, R) prennent presque toute la largeur : l'étiquette se fait plus étroite. */
val SlotValue.narrow get() = badges == null || badges.growth != Growth.NORMAL && badges.fly && badges.ride

/** Vu, mais pas encore reconnu : l'étiquette montre une roue qui tourne. Reconnu mais sans value : une croix. */
val SlotValue.searching get() = value == null && id == null && !unsure

/** Bord foncé de nos étiquettes. */
const val LABEL_EDGE = 0x1E2233

/** Couleurs de nos bordures autour des pets, reconnues et ignorées quand l'app relit l'écran. */
const val FITS_COLOR = 0x22C55E
const val TOO_MUCH_COLOR = 0xEF4444
const val CLOSE_COLOR = 0xF7E600

/** Ce qu'il faut dessiner pour un écran de jeu. */
data class Reading(
    val labels: List<SlotValue>, val trade: TradeResult?, val area: Box,
    /** Grille du sac, pour suivre le défilement. */
    val grid: Grid? = null,
    val petsTab: Boolean = true,
    /** Un pet vient d'apparaître et n'est pas encore confirmé : ne rien conclure sur le trade. */
    val settling: Boolean = false,
    /** Catégories d'objets de l'onglet ouvert, null si tout est possible. */
    val types: Set<String>? = null,
    /** Trade resté visible à côté du sac ouvert. */
    val behind: Reading? = null,
    /** La partie visible du sac : une étiquette n'en dépasse jamais. */
    val window: Box? = null,
) {
    fun moved(dx: Int, dy: Int) =
        Reading(labels.map { it.copy(box = it.box.moved(dx, dy)) }, trade, area.moved(dx, dy), grid?.moved(dx, dy), petsTab, settling, types, behind, window?.moved(dx, dy))
}

class Appraiser(
    private val database: PetDatabase?,
    private val library: PetLibrary,
    val system: ValueSystem = ValueSystem.SHARK,
    private val catalog: Catalog? = null,
) {
    private val pets = database?.pets.orEmpty().associateBy { it.id }

    /** Le trade resté visible à côté du sac. Null si le sac en cache un bout : on n'y lirait que des « ? ». */
    fun readTrade(frame: Frame): Reading? = detectTrade(frame)?.takeIf { it.clear }?.let { read(frame, it) }

    fun read(frame: Frame): Reading? = read(frame, detectScreen(frame))

    fun read(frame: Frame, found: GameScreen?): Reading? = when (val screen = found) {
        null -> null
        is GameScreen.Trade -> {
            // Ton offre est à gauche, côté bouton « + » (vérifié en jeu).
            // Reconnaître un pet est long : toutes les cases sont lues en même temps, l'ordre est gardé.
            val all = (screen.left.map { it to true } + screen.right.map { it to false }).parallelStream()
                .map { (slot, mine) -> java.util.Optional.ofNullable(inTrade(frame, slot)?.copy(mine = mine)) }.collect(java.util.stream.Collectors.toList()).mapNotNull { it.orElse(null) }
            val (mine, theirs) = all.partition { it.mine == true }
            // Une case cachée garde sa place en mémoire jusqu'à ce qu'elle soit de nouveau visible.
            seen = mine + theirs
            Reading(mine + theirs, evaluateTrade(mine.map { it.value }, theirs.map { it.value }), screen.area)
        }
        is GameScreen.Inventory -> {
            val labels = screen.slots.map { appraise(frame, it, screen.types) }
            Reading(labels, null, screen.area, screen.grid, screen.petsTab, types = screen.types)
        }
    }

    private var seen = emptyList<SlotValue>()
    private companion object {
        /** Bien moins que l'écart entre deux images d'un même pet (10), et entre deux pets différents (44). */
        const val UNCHANGED = 4.0
    }

    /**
     * Sous une fiche du jeu, on garde ce qui avait été lu à découvert. La fiche ne reste que le temps du survol :
     * dès qu'elle part, la case est relue. Null si la case cachée n'avait pas de pet.
     */
    private fun inTrade(frame: Frame, slot: Slot): SlotValue? {
        val before = seen.firstOrNull { kotlin.math.abs(it.box.x - slot.box.x) <= 6 && kotlin.math.abs(it.box.y - slot.box.y) <= 6 && kotlin.math.abs(it.box.width - slot.box.width) <= 6 }
        if (slot.covered && before != null) return before.copy(box = slot.box)
        if (slot.hidden) return null
        // Rien n'a bougé dans cette case depuis la dernière lecture : inutile de chercher à nouveau dans toute la base.
        if (before?.value != null && before.badges == slot.badges) Fingerprint.of(frame, slot.box).let { if (it.distance(before.print!!) <= UNCHANGED) return before.copy(box = slot.box) }
        val now = appraise(frame, slot)
        // Exactement la même image, mais une lecture ratée : rien n'a changé.
        val same = now.value == null && before?.value != null && before.print?.let {
            it.distance(now.print!!) <= if (now.badges != null && now.badges == before.badges) 24.0 else PetLibrary.SAME.toDouble()
        } == true
        return if (same) before.copy(box = slot.box) else now
    }

    /** Deux objets presque jumeaux qui valent exactement pareil : inutile de les départager pour donner la value. */
    private fun alike(look: Catalog.Look): Boolean {
        if (!look.good) return false
        val values = look.rivals.map { id -> pets[id]?.takeIf { !it.isPet || look.rivals.size == 1 }?.values?.firstOrNull { it.system == ValueSystem.SHARK }?.value ?: return false }
        return values.all { it == values[0] }
    }

    fun appraise(frame: Frame, box: Box, types: Set<String>? = null): SlotValue = appraise(frame, Slot(box, readBadges(frame, box)), types)

    private fun identify(frame: Frame, box: Box, print: Fingerprint, types: Set<String>?): String? {
        val named = library.identify(print)
        if (catalog == null) return named
        var look = catalog.look(frame, box, types) ?: return named
        // Dans un trade, la catégorie est inconnue. Sans pastilles, le bas de la case aide aussi à trancher.
        if (types == null && !look.sure) catalog.look(frame, box, catalog.things)?.takeIf { it.sure }?.let { look = it }
        val id = look.first
        val sure = look.sure || alike(look)
        // Un nom lu dans le jeu pour cette image exacte vaut mieux qu'une hésitation.
        if (!sure && named != null && library.knows(print)) return named
        // L'image d'abord : un nom lu sur la fiche peut être incomplet (« Shadow Dragon » pour « Shadow Dragon Ducky »).
        return if (sure || id == named) id else named?.takeIf { library.knows(print) }
    }

    private fun appraise(frame: Frame, slot: Slot, types: Set<String>? = null): SlotValue {
        val badges = slot.badges
        val print = Fingerprint.of(frame, slot.box)
        library.confirmed(print)?.let { chosen ->
            val pet = pets[chosen.id]
            if (pet != null) return revalue(SlotValue(slot.box, null, print, badges ?: chosen.badges, pet.name, id = pet.id))
        }
        // Seul un pet a des pastilles.
        val among = types ?: if (badges != null && badges != Badges()) setOf(PETS) else null
        val pet = if (slot.covered) null else identify(frame, slot.box, print, among)?.let(pets::get)
            ?.takeIf { badges != null || !it.isPet } // pastilles floues : la value du pet serait peut-être fausse
        val seen = badges.takeIf { pet?.isPet != false } ?: Badges().takeIf { pet != null }
        return revalue(SlotValue(slot.box, null, print, seen, pet?.name, id = pet?.id))
    }

    /** La value actuelle d'un pet déjà reconnu. */
    fun revalue(slot: SlotValue): SlotValue {
        val pet = pets[slot.id ?: return slot] ?: return slot
        val badges = slot.badges ?: if (pet.isPet) return slot.copy(value = null, shark = null) else Badges()
        fun value(system: ValueSystem) = pet.valueOf(system, badges.growth, badges.fly, badges.ride)
        return slot.copy(value = value(system), shark = value(ValueSystem.SHARK), pet = pet.name)
    }
}

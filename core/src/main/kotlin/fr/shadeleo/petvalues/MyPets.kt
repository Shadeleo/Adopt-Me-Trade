package fr.shadeleo.petvalues

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

/** L'image d'un pet du jeu et son identifiant. [sure] : choisi par le joueur. [badges] : utiles si le jeu les cache. */
@Serializable
data class KnownPet(val id: String, val print: Fingerprint, val sure: Boolean = false, val badges: Badges? = null)

/** Les pets nommés, gardés sur l'appareil. */
class MyPets(private val file: Path) {
    // D'anciennes versions gardaient des fiches encore vides : elles ressemblaient à n'importe quel pet pâle.
    var pets: List<KnownPet> = readSafely(file) { Json.decodeFromString<List<KnownPet>>(it) }.orEmpty().filter { it.sure || !it.print.blank }; private set

    /** Un ancien nom lu trop court (un autre pet a ce nom en plus long) n'est plus utilisé. */
    fun library(database: PetDatabase? = null): PetLibrary {
        val names = database?.pets.orEmpty().filter { it.isPet }.map { it.name }
        val (chosen, read) = pets.partition { it.sure }
        return PetLibrary(read.filter { pet -> names.none { it.startsWith(pet.id + " ") } }.map { it.id to it.print }, chosen)
    }

    /** Associe cette image à un pet. La même image déjà nommée est corrigée ; un pet ressemblant est gardé. */
    fun name(print: Fingerprint, id: String, sure: Boolean = false, badges: Badges? = null) {
        pets = pets.filter { it.print.distance(print) > PetLibrary.SAME } + KnownPet(id, print, sure, badges)
        writeSafely(file, Json.encodeToString(pets))
    }

    fun forget(print: Fingerprint) {
        pets = pets.filter { it.print.distance(print) > PetLibrary.SAME }
        writeSafely(file, Json.encodeToString(pets))
    }
}

/**
 * Une value (en Shark) choisie par le joueur, pour une version précise d'un pet.
 * [shark] est null pour un objet du jeu absent du site, en attente de sa value. [type] ne sert qu'aux ajouts du joueur.
 */
@Serializable
data class MyValue(val id: String, val badges: Badges, val shark: Double?, val type: String = PETS)

/** Les values changées à la main. Elles passent avant celles de pet.bd et survivent à ses mises à jour. */
class MyValues(private val file: Path) {
    var values: List<MyValue> = readSafely(file) { Json.decodeFromString<List<MyValue>>(it) }.orEmpty(); private set

    /** [type] : catégorie d'un objet ajouté par le joueur, déduite de l'onglet ouvert. */
    fun set(id: String, badges: Badges, shark: Double, type: String = PETS) =
        store(without(id, badges) + MyValue(id, badges, shark, values.firstOrNull { it.id == id }?.type ?: type))
    fun reset(id: String, badges: Badges) = store(without(id, badges))

    /** Un objet vu dans le jeu mais inconnu du site : il attend sa value. */
    fun discover(name: String, type: String): String = (OWN + name).also { id ->
        if (values.none { it.id == id }) store(values + MyValue(id, Badges(), null, type))
    }

    fun replace(next: List<MyValue>) { if (next != values) store(next) }

    private fun without(id: String, badges: Badges) = values.filterNot { it.id == id && it.badges == badges }
    private fun store(next: List<MyValue>) { values = next; writeSafely(file, Json.encodeToString(next)) }

    companion object {
        /** Début de l'identifiant d'un pet absent de pet.bd, ajouté par le joueur. */
        const val OWN = "perso/"
    }
}

/** Ce que le joueur a choisi. [pet] est null pour un pet absent de la liste ; [shark] est null s'il garde la value du site. */
class Correction(val pet: PetEntry?, val shark: Double?, val name: String)

/** Lit « 1 234,5 » comme « 1234.5 ». Null si ce n'est pas une value. */
fun readAmount(text: String): Double? =
    text.filterNot { it.isWhitespace() || it == '\u00A0' || it == '\u202F' }.replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() && it in 0.0..1e7 }

/** Range la correction de cette case. [types] : catégories de l'onglet ouvert. */
fun PetDatabase.correct(slot: SlotValue, correction: Correction, types: Set<String>?, mine: MyPets, values: MyValues) {
    val badges = slot.badges ?: Badges()
    val id = correction.pet?.id ?: (MyValues.OWN + correction.name.ifEmpty { "Mon pet ${values.values.size + 1}" })
    if ((id != slot.id || slot.value == null) && slot.print != null) mine.name(slot.print, id, sure = true, badges = badges)
    if (correction.shark != null) values.set(id, badgesOf(id, badges), correction.shark, types?.firstOrNull() ?: PETS) else values.reset(id, badgesOf(id, badges))
}

/** Oublie ce que le joueur avait changé pour cette case. */
fun PetDatabase.forget(slot: SlotValue, mine: MyPets, values: MyValues) {
    slot.id?.let { values.reset(it, badgesOf(it, slot.badges ?: Badges())) }
    slot.print?.let(mine::forget)
}

/** Seuls les pets ont des versions (Neon, Fly…). */
private fun PetDatabase.badgesOf(id: String, badges: Badges) = if (pets.firstOrNull { it.id == id }?.isPet == false) Badges() else badges

/** À appeler avant [withFrost]. */
fun PetDatabase.withMine(mine: List<MyValue>): PetDatabase {
    if (mine.isEmpty()) return this
    val byPet = mine.groupBy { it.id }
    fun List<MyValue>.entries() = mapNotNull { one -> one.shark?.let { VariantValue(one.badges.growth, one.badges.fly, one.badges.ride, ValueSystem.SHARK, it) } }
    val changed = pets.map { pet ->
        val own = byPet[pet.id] ?: return@map pet
        if (!pet.isPet) pet.copy(values = listOf(own.last().copy(badges = Badges())).entries())
        else pet.copy(values = pet.values.filter { v -> own.none { it.badges == Badges(v.growth, v.fly, v.ride) } } + own.entries())
    }
    val added = byPet.filterKeys { it.startsWith(MyValues.OWN) }.map { (id, own) -> PetEntry(id, id.removePrefix(MyValues.OWN), values = own.entries(), type = own[0].type) }
    return copy(pets = changed + added)
}

private fun <T> readSafely(file: Path, decode: (String) -> T): T? = runCatching { decode(Files.readAllBytes(file).decodeToString()) }.getOrElse {
    // Fichier illisible : on le garde de côté plutôt que de l'écraser.
    if (Files.exists(file)) Files.move(file, file.resolveSibling("${file.fileName}.abime"), StandardCopyOption.REPLACE_EXISTING)
    null
}

private fun writeSafely(file: Path, text: String) {
    val target = file.toAbsolutePath()
    Files.createDirectories(target.parent)
    val temporary = Files.createTempFile(target.parent, "valeurs", ".tmp")
    try {
        Files.write(temporary, text.encodeToByteArray())
        Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING)
    } finally {
        Files.deleteIfExists(temporary)
    }
}

/** Le pet qui porte exactement ce nom, sans tenir compte des majuscules. */
fun PetDatabase.named(text: String): PetEntry? = pets.firstOrNull { it.name.equals(text.trim(), ignoreCase = true) }

/** Propositions pendant la frappe : d'abord les noms qui commencent par le texte. */
fun PetDatabase.suggest(text: String, limit: Int = 6): List<PetEntry> {
    val query = text.trim()
    if (query.isEmpty()) return emptyList()
    return pets.filter { it.name.contains(query, ignoreCase = true) }
        .sortedWith(compareBy({ !it.name.startsWith(query, ignoreCase = true) }, { it.name.length }, { it.name })).take(limit)
}

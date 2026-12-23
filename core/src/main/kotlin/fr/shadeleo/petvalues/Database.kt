package fr.shadeleo.petvalues

import kotlinx.serialization.Serializable

@Serializable
enum class ValueSystem { SHARK, FROST }

@Serializable
enum class Growth { NORMAL, NEON, MEGA }

@Serializable
data class VariantValue(
    val growth: Growth = Growth.NORMAL,
    val fly: Boolean = false,
    val ride: Boolean = false,
    val system: ValueSystem,
    val value: Double,
)

/** [type] : « pets », ou la catégorie d'un objet (« toys », « vehicles »...), qui n'a qu'une seule value. */
@Serializable
data class PetEntry(
    val id: String, val name: String, val image: String? = null, val values: List<VariantValue>, val type: String = PETS,
) {
    val isPet get() = type == PETS

    fun valueOf(system: ValueSystem, growth: Growth, fly: Boolean, ride: Boolean): Double? =
        values.firstOrNull { it.system == system && (!isPet || it.growth == growth && it.fly == fly && it.ride == ride) }?.value
}

@Serializable
data class PetDatabase(val credit: String, val fetchedAtMillis: Long, val pets: List<PetEntry>)

const val PETS = "pets"

/** Une value Frost est la value Shark divisée par celle du Frost Dragon Fly Ride (vérifié sur le site). */
const val SHARK_PER_FROST = 340.0

fun PetDatabase.withFrost() = copy(pets = pets.map { pet ->
    if (pet.values.any { it.system == ValueSystem.FROST }) pet
    else pet.copy(values = pet.values + pet.values.map { it.copy(system = ValueSystem.FROST, value = it.value / SHARK_PER_FROST) })
})

/** Renvoie les problèmes trouvés ; une liste vide signifie que la mise à jour est acceptable. */
fun validateUpdate(new: PetDatabase, previous: PetDatabase?): List<String> = buildList {
    if (new.pets.isEmpty()) add("base vide")
    if (new.pets.any { it.id.isBlank() || it.name.isBlank() }) add("pet sans identifiant ou sans nom")
    if (new.pets.distinctBy { it.id }.size != new.pets.size) add("identifiant en double")
    if (new.pets.any { it.values.isEmpty() }) add("pet sans value")
    if (new.pets.any { pet -> pet.values.any { !it.value.isFinite() || it.value < 0 } }) add("value invalide")
    if (new.pets.any { pet -> pet.values.distinctBy { it.copy(value = 0.0) }.size != pet.values.size }) {
        add("variante en double")
    }
    if (previous != null && new.pets.size < previous.pets.size * 0.8) add("trop de pets ont disparu")
}

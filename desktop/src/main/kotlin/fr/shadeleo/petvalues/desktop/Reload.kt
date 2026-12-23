package fr.shadeleo.petvalues.desktop

import fr.shadeleo.petvalues.PetDatabase
import fr.shadeleo.petvalues.validateUpdate

/** Garde les values actuelles si le nouveau fichier est absent ou abîmé. Le texte est null quand tout va bien. */
fun reload(fresh: PetDatabase?, current: PetDatabase?): Pair<PetDatabase?, String?> = when {
    fresh == null -> current to "Fichier pet.bd introuvable"
    validateUpdate(fresh, current).isNotEmpty() -> current to "pet.bd incorrect, values gardées"
    else -> fresh to null
}

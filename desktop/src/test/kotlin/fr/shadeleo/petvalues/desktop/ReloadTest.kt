package fr.shadeleo.petvalues.desktop

import fr.shadeleo.petvalues.*
import kotlin.test.*

class ReloadTest {
    private val good = PetDatabase("", 0, listOf(PetEntry("Dog", "Dog", values = listOf(VariantValue(system = ValueSystem.SHARK, value = 1.0)))))
    @Test fun rechargement() {
        assertEquals(good to null, reload(good, null))
        assertEquals(good to "Fichier pet.bd introuvable", reload(null, good))
        assertEquals(good to "pet.bd incorrect, values gardées", reload(good.copy(pets = emptyList()), good))
    }
}

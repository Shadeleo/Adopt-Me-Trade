package fr.shadeleo.petvalues

import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.*

/** Vérifie pet.bd s'il est présent (il n'est jamais publié). */
class PetFileTest {
    @Test fun fichierLisibleEtComplet() {
        val file = Path.of("../pet.bd")
        if (!Files.exists(file)) return
        val database = assertNotNull(DatabaseStore(file).load())
        assertEquals(emptyList(), validateUpdate(database, null))
        assertTrue(database.pets.all { it.values.size == if (it.isPet) 12 else 1 })
        val bat = assertNotNull(database.named("Bat Dragon"))
        assertEquals(0.4, database.pets.first { it.id == "toys/Ukulele" }.valueOf(ValueSystem.SHARK, Growth.NEON, true, true))
        println("pet.bd : ${database.pets.size} pets ; Bat Dragon ${bat.valueOf(ValueSystem.SHARK, Growth.NORMAL, false, false)}, Mega FR ${bat.valueOf(ValueSystem.SHARK, Growth.MEGA, true, true)}")
    }
}

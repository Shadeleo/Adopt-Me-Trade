package fr.shadeleo.petvalues

import java.nio.file.Files
import java.time.Instant
import kotlin.test.*

class DatabaseTest {
    private val day1 = Instant.parse("2026-12-23T10:00:00Z")
    private val directory = Files.createTempDirectory("petvalues")
    private val file = directory.resolve("values.json")
    private val store = DatabaseStore(file)

    @AfterTest fun clean() { directory.toFile().deleteRecursively() }

    private fun pet(id: String, value: Double = 10.0) =
        PetEntry(id, "Pet $id", values = listOf(VariantValue(system = ValueSystem.SHARK, value = value)))
    private fun database(vararg pets: PetEntry) = PetDatabase("test", 0, pets.toList())

    @Test fun variantePreciseOuRien() {
        val pet = PetEntry("a", "A", values = listOf(
            VariantValue(Growth.NEON, fly = true, ride = true, system = ValueSystem.FROST, value = 42.0)))
        assertEquals(42.0, pet.valueOf(ValueSystem.FROST, Growth.NEON, true, true))
        assertNull(pet.valueOf(ValueSystem.SHARK, Growth.NEON, true, true))
        assertNull(pet.valueOf(ValueSystem.FROST, Growth.MEGA, true, true))
    }

    @Test fun refuseLesBasesInvalides() {
        assertTrue(validateUpdate(database(), null).isNotEmpty())
        assertTrue(validateUpdate(database(pet("a"), pet("a")), null).isNotEmpty())
        assertTrue(validateUpdate(database(pet("a", -1.0)), null).isNotEmpty())
        val ten = database(*(1..10).map { pet("$it") }.toTypedArray())
        assertTrue(validateUpdate(database(*(1..7).map { pet("$it") }.toTypedArray()), ten).isNotEmpty())
        assertTrue(validateUpdate(ten, ten).isEmpty())
    }

    @Test fun refuseLesPieges() {
        assertTrue(validateUpdate(database(pet("a")).copy(fetchedAtMillis = System.currentTimeMillis() + 2 * 86_400_000L), null).isNotEmpty())
        assertTrue(validateUpdate(database(pet("a", 1e300)), null).isNotEmpty())
        assertTrue(validateUpdate(database(pet("a".repeat(5_000))), null).isNotEmpty())
    }

    @Test fun fichierCorrompuPuisRepare() {
        Files.writeString(file, "{pas du json")
        assertNull(store.load())
        store.save(database(pet("a")))
        assertEquals("a", store.load()?.pets?.single()?.id)
    }

    @Test fun ancienneApres48Heures() {
        val db = database(pet("a")).copy(fetchedAtMillis = day1.toEpochMilli())
        assertFalse(db.isStale(day1.plusSeconds(48 * 3600)))
        assertTrue(db.isStale(day1.plusSeconds(48 * 3600 + 1)))
    }
}

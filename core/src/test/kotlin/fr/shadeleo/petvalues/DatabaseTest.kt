package fr.shadeleo.petvalues

import java.nio.file.Files
import java.time.Instant
import kotlin.test.*

class DatabaseTest {
    private val day1 = Instant.parse("2026-12-23T10:00:00Z")
    private val day2 = Instant.parse("2026-12-24T08:00:00Z")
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

    @Test fun uneSeuleMiseAJourParJour() {
        var calls = 0
        val updater = DailyUpdater({ calls++; database(pet("a")) }, store)
        assertIs<UpdateResult.Updated>(updater.update(day1))
        assertEquals(UpdateResult.NotDue, updater.update(day1.plusSeconds(3600)))
        assertIs<UpdateResult.Updated>(updater.update(day2))
        assertEquals(2, calls)
        assertEquals(day2.toEpochMilli(), store.load()?.fetchedAtMillis)
    }

    @Test fun baseInvalideGardeLAncienne() {
        DailyUpdater({ database(pet("a")) }, store).update(day1)
        assertIs<UpdateResult.Rejected>(DailyUpdater({ database() }, store).update(day2))
        assertEquals("a", store.load()?.pets?.single()?.id)
    }

    @Test fun panneReseauReessayeeApresUneHeure() {
        DailyUpdater({ database(pet("a")) }, store).update(day1)
        var calls = 0
        val updater = DailyUpdater({ calls++; error("hors ligne") }, store)
        assertIs<UpdateResult.Failed>(updater.update(day2))
        assertEquals(UpdateResult.NotDue, updater.update(day2.plusSeconds(60)))
        assertIs<UpdateResult.Failed>(updater.update(day2.plusSeconds(3600)))
        assertEquals(2, calls)
        assertNotNull(store.load())
    }

    @Test fun fichierCorrompuPuisRepare() {
        Files.writeString(file, "{pas du json")
        assertNull(store.load())
        assertIs<UpdateResult.Updated>(DailyUpdater({ database(pet("a")) }, store).update(day1))
        assertNotNull(store.load())
    }

    @Test fun ancienneApres48Heures() {
        val db = database(pet("a")).copy(fetchedAtMillis = day1.toEpochMilli())
        assertFalse(db.isStale(day1.plusSeconds(48 * 3600)))
        assertTrue(db.isStale(day1.plusSeconds(48 * 3600 + 1)))
    }
}

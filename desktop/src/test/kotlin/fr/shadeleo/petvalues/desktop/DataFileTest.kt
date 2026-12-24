package fr.shadeleo.petvalues.desktop

import fr.shadeleo.petvalues.*
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.*

class DataFileTest {
    private val folder = Files.createTempDirectory("donnees")
    @AfterTest fun clean() { folder.toFile().deleteRecursively() }

    private fun base(): ByteArray {
        val file = Files.createTempFile("pet", ".bd")
        DatabaseStore(file).save(PetDatabase("essai", 1, listOf(PetEntry("A", "A", null, listOf(VariantValue(system = ValueSystem.SHARK, value = 2.0))))))
        return Files.readAllBytes(file).also { Files.delete(file) }
    }

    private fun zip(vararg files: Pair<String, ByteArray>): Path = folder.resolve("Values-Adopt-Me-donnees (1).zip").also { path ->
        ZipOutputStream(Files.newOutputStream(path)).use { out -> for ((name, bytes) in files) { out.putNextEntry(ZipEntry(name)); out.write(bytes) } }
    }

    @Test fun installeSansToucherAuxReglages() {
        Files.writeString(folder.resolve("mes-pets.json"), "à moi")
        zip("pet.bd" to base(), "images-pets/a.png" to byteArrayOf(1), "mes-pets.json" to byteArrayOf(2))
        installData(assertNotNull(findData(folder)), folder)
        assertEquals("A", DatabaseStore(folder.resolve("pet.bd")).load()!!.pets.single().name)
        assertTrue(Files.exists(folder.resolve("images-pets/a.png")))
        assertEquals("à moi", Files.readString(folder.resolve("mes-pets.json")))
        assertEquals(4, Files.list(folder).use { it.count() }) // rien de temporaire ne reste
    }

    @Test fun refuseUneArchiveIncomplete() {
        Files.createDirectories(folder.resolve("images-pets")); Files.writeString(folder.resolve("images-pets/b.png"), "avant")
        assertFailsWith<IOException> { installData(zip("images-pets/a.png" to byteArrayOf(1)), folder) }
        assertTrue(Files.exists(folder.resolve("images-pets/b.png")))
        assertFalse(Files.exists(folder.resolve("pet.bd")))
    }

    @Test fun refuseDeSortirDuDossier() {
        assertFailsWith<IOException> { installData(zip("../dehors.txt" to byteArrayOf(1), "pet.bd" to base()), folder) }
        assertFalse(Files.exists(folder.resolveSibling("dehors.txt")))
    }

    @Test fun refuseUnIndexPiege() {
        for (name in listOf("\\\\\\\\serveur\\\\partage\\\\a.png", "../a.png", "C:/a.png", "/a.png")) {
            assertFailsWith<IOException>(name) { installData(zip("pet.bd" to base(), "images-pets/index.json" to """{"A":"$name"}""".toByteArray()), folder) }
            assertFalse(Files.exists(folder.resolve("pet.bd")))
        }
    }

    @Test fun sArreteDesQueCestTropGrand() {
        assertFailsWith<IOException> { installData(zip("pet.bd" to base(), "gros" to ByteArray(5_000_000)), folder, limit = 1_000_000) }
        assertEquals(1, Files.list(folder).use { it.count() }) // seulement l'archive
    }

    /** Le vrai fichier envoyé sur le dépôt privé, s'il est là : toutes les images doivent se lire. */
    @Test fun vraiesDonnees() {
        val real = findData(File("../build/donnees").toPath()) ?: return
        installData(real, folder)
        val pets = DatabaseStore(folder.resolve("pet.bd")).load()!!.pets
        val images = assertNotNull(loadPictures(folder.resolve("images-pets")))
        println("vraies données : ${pets.size} pets et objets, ${images.size} images")
        assertTrue(pets.size > 2000 && images.size > 2000)
    }

    @Test fun versionDuStore() {
        val bundled = Files.createDirectories(folder.resolve("paquet/images-pets")).parent
        val mine = Files.createDirectories(folder.resolve("moi"))
        fun save(where: Path, date: Long, value: Double) = DatabaseStore(where.resolve("pet.bd"))
            .save(PetDatabase("essai", date, listOf(PetEntry("A", "A", null, listOf(VariantValue(system = ValueSystem.SHARK, value = value))))))
        fun value() = DatabaseStore(mine.resolve("pet.bd")).load()!!.pets.single().values.single().value
        for (name in listOf("a.png", "index.json")) Files.writeString(bundled.resolve("images-pets/$name"), "x")
        save(bundled, 10, 2.0)
        copyBundled(bundled, mine)
        assertEquals(2.0, value())
        assertEquals(2, Files.list(mine.resolve("images-pets")).use { it.count() })
        save(mine, 20, 3.0); copyBundled(bundled, mine) // mise à jour prise avec le bouton : gardée
        assertEquals(3.0, value())
        save(bundled, 30, 4.0); copyBundled(bundled, mine) // nouvelle version de l'app
        assertEquals(4.0, value())
        Files.writeString(mine.resolve("pet.bd"), "abîmé"); copyBundled(bundled, mine)
        assertEquals(4.0, value())
    }
}

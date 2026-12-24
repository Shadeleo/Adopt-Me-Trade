package fr.shadeleo.petvalues.desktop

import fr.shadeleo.petvalues.*
import java.nio.file.Files
import kotlin.test.*

class DownloadTest {
    @Test fun allerRetour() {
        val folder = Files.createTempDirectory("excel")
        try {
            val site = PetDatabase("", 0, listOf(PetEntry("Dog", "Dog", values = listOf(VariantValue(system = ValueSystem.SHARK, value = 2.0)))))
            val excel = ExcelBase(folder.resolve("a/base.xlsx"), folder.resolve("b/copie.xlsx"))
            assertNull(excel.edits(site, emptyList()), "aucun classeur")
            assertTrue(excel.write(site))
            assertNull(excel.edits(site, emptyList()), "rien de changé")
            Files.write(excel.file, site.withMine(listOf(MyValue("Dog", Badges(), 3.5))).toExcel())
            Files.setLastModifiedTime(excel.file, java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis() + 5000))
            assertEquals(listOf(MyValue("Dog", Badges(), 3.5)), excel.edits(site, emptyList()))
            Files.write(excel.file, byteArrayOf(1, 2, 3))
            Files.setLastModifiedTime(excel.file, java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis() + 9000))
            assertFails { excel.edits(site, emptyList()) }
            assertNull(excel.edits(site, emptyList()), "un classeur abîmé n'est signalé qu'une fois")
        } finally { folder.toFile().deleteRecursively() }
    }

    /** Un fichier déposé par un site dans Téléchargements ne doit jamais changer les values. */
    @Test fun classeurHorsDesTelechargements() {
        val home = Files.createTempDirectory("maison")
        try {
            val file = workbook(dataFolder(home, null))
            assertTrue(file.startsWith(home.resolve("ValuesAdoptMe")), "$file")
            assertFalse(file.startsWith(home.resolve("Downloads")))
        } finally { home.toFile().deleteRecursively() }
    }

    @Test fun imagesVues() {
        val folder = Files.createTempDirectory("vues")
        try {
            val file = folder.resolve("vues.bin")
            val pixels = IntArray(576) { it * 7919 and 0xFFFFFF }
            SeenMemory(file).save(mapOf(setOf("toys", "other") to listOf(Seen(pixels, "toys/Ball", Badges())), null to listOf(Seen(pixels, "Dog", Badges(Growth.MEGA, true, true)))))
            val again = SeenMemory(file)
            assertContentEquals(pixels, again.of(setOf("other", "toys")).single().pixels)
            assertEquals(Badges(Growth.MEGA, true, true), again.of(null).single().badges)
            Files.write(file, byteArrayOf(9, 9))
            assertTrue(SeenMemory(file).of(null).isEmpty())
        } finally { folder.toFile().deleteRecursively() }
    }
}

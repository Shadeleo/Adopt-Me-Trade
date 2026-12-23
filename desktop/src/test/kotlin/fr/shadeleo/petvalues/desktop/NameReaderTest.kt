package fr.shadeleo.petvalues.desktop

import fr.shadeleo.petvalues.*
import org.junit.jupiter.api.condition.EnabledOnOs
import org.junit.jupiter.api.condition.OS
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.*

class NameReaderTest {
    @EnabledOnOs(OS.WINDOWS)
    @Test fun nomsLusDansLesVraiesFiches() = WindowsText().use { text ->
        val database = PetDatabase("", 0, listOf("Caramelgeist", "Flash Weasel", "Dog").map { PetEntry(it, it, values = emptyList()) })
        for ((file, name) in listOf("trade-bulles" to "Caramelgeist", "inventaire-gris" to "Flash Weasel")) {
            val image = ImageIO.read(File("../core/src/test/resources/$file.png"))
            val frame = Frame(image.width, image.height, image.getRGB(0, 0, image.width, image.height, null, 0, image.width))
            val start = System.nanoTime()
            val (print, pet) = assertNotNull(petOnCard(frame, database, PetLibrary(emptyList()), read = text::read))
            println("nom lu : ${pet.name} en ${(System.nanoTime() - start) / 1_000_000} ms")
            assertEquals(name, pet.name)
            // Déjà connu : on ne relit pas.
            assertNull(petOnCard(frame, database, PetLibrary(listOf(pet.id to print)), read = { fail("relu") }))
            // Absent de la liste : le nom lu est signalé, rien n'est appris.
            var unknown: String? = null
            assertNull(petOnCard(frame, database.copy(pets = emptyList()), PetLibrary(emptyList()), onUnknown = { name, _ -> unknown = name }, read = text::read))
            assertEquals(name, unknown)
        }
    }
}

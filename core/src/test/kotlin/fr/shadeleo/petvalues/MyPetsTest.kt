package fr.shadeleo.petvalues

import java.nio.file.Files
import javax.imageio.ImageIO
import kotlin.test.*

class MyPetsTest {
    private val folder = Files.createTempDirectory("mypets")
    private val file = folder.resolve("pets.json")
    @AfterTest fun clean() { folder.toFile().deleteRecursively() }

    private fun frame(name: String): Frame {
        val image = ImageIO.read(javaClass.getResource("/$name.png"))
        return Frame(image.width, image.height, image.getRGB(0, 0, image.width, image.height, null, 0, image.width))
    }

    @Test fun petsDuVraiInventaireBienSepares() {
        val f = frame("inventaire-gris")
        val prints = (detectScreen(f) as GameScreen.Inventory).slots.map { Fingerprint.of(f, it.box) }
        val dragons = setOf(0, 1, 2, 3)
        var same = 0.0; var different = 255.0
        for (a in prints.indices) for (b in prints.indices) if (a < b) {
            val d = prints[a].distance(prints[b])
            if (a in dragons && b in dragons) same = maxOf(same, d) else different = minOf(different, d)
        }
        println("inventaire réel : même pet <= %.1f, pets différents >= %.1f".format(same, different))
        assertTrue(same < 36 && different > 44)
    }

    private fun pet(name: String, value: Double) = PetEntry(name, name, values = listOf(
        VariantValue(system = ValueSystem.SHARK, value = value), VariantValue(Growth.NEON, system = ValueSystem.SHARK, value = value * 4)))
    private val database = PetDatabase("test", 0, listOf(pet("Shadow Dragon", 700.0), pet("Dragon", 0.5), pet("Dog", 0.1)))

    @Test fun nommerUneFoisSuffitEtSeCorrige() {
        val f = frame("inventaire-gris")
        val first = Appraiser(null, PetLibrary(emptyList())).read(f)!!.labels[0]
        MyPets(file).name(first.print!!, "Dog")
        MyPets(file).name(first.print!!, "Dragon") // erreur corrigée
        val mine = MyPets(file) // relu depuis le disque, comme au prochain lancement
        assertEquals(1, mine.pets.size)
        val values = Appraiser(database, mine.library()).read(f)!!.labels.map { it.value }
        assertEquals(listOf(0.5, 0.5, 0.5, 0.5, null, null, null, null), values)
    }

    @Test fun rechercheParNom() {
        assertEquals(listOf("Dragon", "Shadow Dragon"), database.suggest("dra").map { it.name })
        assertEquals("Dog", database.named(" dog ")?.name)
        assertNull(database.named("do"))
        assertTrue(database.suggest(" ").isEmpty())
    }

    @Test fun fichierAbimeMisDeCote() {
        Files.write(file, "pas du json".encodeToByteArray())
        assertEquals(emptyList(), MyPets(file).pets)
        assertTrue(Files.exists(folder.resolve("pets.json.abime")))
    }

    /** Le bug du Ducky à 800 : la fiche ne donnait que la première ligne du nom. */
    @Test fun nomTropCourtIgnoreMaisChoixDuJoueurGarde() {
        val f = frame("inventaire-gris")
        val print = Appraiser(null, PetLibrary(emptyList())).read(f)!!.labels[0].print!!
        val database = PetDatabase("", 0, listOf(pet("Shadow Dragon", 868.0), pet("Shadow Dragon Ducky", 0.36)))
        MyPets(file).name(print, "Shadow Dragon")
        assertNull(MyPets(file).library(database).identify(print))
        MyPets(file).name(print, "Shadow Dragon Ducky", sure = true, badges = Badges())
        assertEquals("Shadow Dragon Ducky", MyPets(file).library(database).confirmed(print)?.id)
        assertEquals(0.36, Appraiser(database, MyPets(file).library(database)).read(f)!!.labels[0].value)
        MyPets(file).forget(print)
        assertNull(MyPets(file).library(database).confirmed(print))
    }

    @Test fun valueChangeeALaMain() {
        val values = MyValues(folder.resolve("values.json"))
        values.set("Dog", Badges(), 3.4); values.set("Dog", Badges(), 6.8)
        values.set(MyValues.OWN + "Zorglub", Badges(Growth.NEON), 12.0)
        val saved = MyValues(folder.resolve("values.json")).values
        assertEquals(2, saved.size)
        val changed = database.withMine(saved).withFrost()
        fun value(id: String, growth: Growth, system: ValueSystem = ValueSystem.SHARK) = changed.pets.first { it.id == id }.valueOf(system, growth, false, false)
        assertEquals(6.8, value("Dog", Growth.NORMAL))
        assertEquals(6.8 / SHARK_PER_FROST, value("Dog", Growth.NORMAL, ValueSystem.FROST)!!, 1e-9)
        assertEquals(0.4, value("Dog", Growth.NEON), "les autres versions gardent la value du site")
        assertEquals(12.0, value("perso/Zorglub", Growth.NEON))
        assertNull(value("perso/Zorglub", Growth.NORMAL))
        values.reset("Dog", Badges())
        assertEquals(0.1, database.withMine(values.values).pets.first { it.id == "Dog" }.valueOf(ValueSystem.SHARK, Growth.NORMAL, false, false))
    }
}

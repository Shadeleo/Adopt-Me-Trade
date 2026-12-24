package fr.shadeleo.petvalues

import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.*

class OnlineTest {
    private val folder: Path = Files.createTempDirectory("enligne")
    @AfterTest fun clean() { folder.toFile().deleteRecursively() }

    private fun base(day: Long, value: Double, vararg names: String) = PetDatabase("t", day, names.map { PetEntry(it, it, values = listOf(VariantValue(system = ValueSystem.SHARK, value = value))) })
    private fun bytes(database: PetDatabase) = kotlinx.serialization.json.Json.encodeToString(PetDatabase.serializer(), database).encodeToByteArray()
    private val picture = java.io.ByteArrayOutputStream().also { javax.imageio.ImageIO.write(java.awt.image.BufferedImage(72, 72, 2), "png", it) }.toByteArray()
    private val asked = java.util.Collections.synchronizedList(mutableListOf<String>())
    private val keys = java.security.KeyPairGenerator.getInstance("EC").apply { initialize(256) }.generateKeyPair()
    private val key = java.util.Base64.getEncoder().encodeToString(keys.public.encoded)
    private fun hex(bytes: ByteArray) = java.security.MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    /** Ce que le projet met en ligne : les fichiers, la liste de leurs empreintes, et la signature de cette liste. */
    private fun published(vararg files: Pair<String, ByteArray>): Map<String, ByteArray> {
        val list = files.joinToString("") { (name, bytes) -> "${hex(bytes)} $name\n" }.encodeToByteArray()
        val signature = java.security.Signature.getInstance("SHA256withECDSA").run { initSign(keys.private); update(list); sign() }
        return files.toMap() + mapOf("empreintes.txt" to list, "empreintes.sig" to signature)
    }
    private fun online(files: Map<String, ByteArray>) = OnlineValues(key) { name, _ -> asked += name; files[name] ?: throw IOException("absent") }
    private fun online(vararg files: Pair<String, ByteArray>) = online(published(*files))
    private val index = "images-pets/index.json" to """{"Cat":"0.png","Dog":"1.png"}""".encodeToByteArray()
    private fun saved() = DatabaseStore(folder.resolve("pet.bd")).load()

    @Test fun nouvellesValuesEtImagesManquantes() {
        val fresh = base(2, 9.0, "Cat", "Dog")
        val result = online("pet.bd" to bytes(fresh), index, "images-pets/1.png" to picture).update(folder, base(1, 5.0, "Cat")) { it == "0.png" }
        assertEquals(Refreshed.Updated(fresh, 1), result)
        assertEquals(fresh, saved())
        assertTrue(Files.exists(folder.resolve("images-pets/1.png")))
        assertEquals(listOf("empreintes.txt", "empreintes.sig", "pet.bd", "images-pets/index.json", "images-pets/1.png"), asked) // l'image déjà là n'est pas reprise
    }

    @Test fun rienDeNouveau() {
        assertEquals(Refreshed.UpToDate, online("pet.bd" to bytes(base(1, 9.0, "Cat"))).update(folder, base(1, 5.0, "Cat")))
        assertNull(saved())
    }

    @Test fun sansInternetOuCoupureRienNeChange() {
        assertIs<Refreshed.Offline>(online().update(folder, base(1, 5.0, "Cat")))
        assertIs<Refreshed.Offline>(online("pet.bd" to bytes(base(2, 9.0, "Cat")), index, "images-pets/0.png" to picture).update(folder, base(1, 5.0, "Cat")))
        assertNull(saved())
    }

    @Test fun fichiersSuspectsRefuses() {
        val old = base(1, 5.0, "Cat", "Dog", "Owl", "Cow", "Bee")
        assertIs<Refreshed.Refused>(online("pet.bd" to "<html>".encodeToByteArray()).update(folder, old))
        assertIs<Refreshed.Refused>(online("pet.bd" to bytes(base(2, 9.0, "Cat"))).update(folder, old)) // presque tout a disparu
        val fresh = "pet.bd" to bytes(base(2, 9.0, "Cat", "Dog"))
        assertIs<Refreshed.Refused>(online(fresh, "images-pets/index.json" to """{"Cat":"../x.png"}""".encodeToByteArray()).update(folder, null))
        assertIs<Refreshed.Refused>(online(fresh, index, "images-pets/0.png" to picture.copyOf(60)).update(folder, null))
        assertNull(saved())
    }

    /** Quelqu'un qui aurait volé le GitHub du projet ne peut rien changer : il n'a pas la clé secrète. */
    @Test fun githubPirateRefuse() {
        val old = base(1, 5.0, "Cat", "Dog")
        val real = published("pet.bd" to bytes(base(2, 9.0, "Cat", "Dog")), index, "images-pets/0.png" to picture, "images-pets/1.png" to picture)
        val false1 = real + ("pet.bd" to bytes(base(3, 9000.0, "Cat", "Dog")))
        assertIs<Refreshed.Refused>(online(false1).update(folder, old))
        // Il refait aussi la liste des empreintes, signée avec sa propre clé.
        val thief = java.security.KeyPairGenerator.getInstance("EC").apply { initialize(256) }.generateKeyPair()
        val list = "${hex(false1.getValue("pet.bd"))} pet.bd\n".encodeToByteArray()
        val signature = java.security.Signature.getInstance("SHA256withECDSA").run { initSign(thief.private); update(list); sign() }
        assertIs<Refreshed.Refused>(online(false1 + mapOf("empreintes.txt" to list, "empreintes.sig" to signature)).update(folder, old))
        assertIs<Refreshed.Refused>(online(real + ("empreintes.sig" to ByteArray(0))).update(folder, old))
        val other = java.io.ByteArrayOutputStream().also { javax.imageio.ImageIO.write(java.awt.image.BufferedImage(72, 72, 1), "png", it) }.toByteArray()
        assertIs<Refreshed.Refused>(online(real + ("images-pets/1.png" to other)).update(folder, old))
        assertIs<Refreshed.Refused>(online(real + ("images-pets/index.json" to """{"Cat":"1.png","Dog":"0.png"}""".encodeToByteArray())).update(folder, old))
        assertNull(saved())
        assertIs<Refreshed.Updated>(online(real).update(folder, old))
    }

    /** Les corrections du joueur passent toujours avant les nouvelles values. */
    @Test fun correctionsGardees() {
        val mine = listOf(MyValue("Cat", Badges(), 7.5))
        val after = base(2, 9.0, "Cat", "Dog").withMine(mine)
        assertEquals(listOf(7.5, 9.0), after.pets.map { it.valueOf(ValueSystem.SHARK, Growth.NORMAL, false, false) })
    }
}

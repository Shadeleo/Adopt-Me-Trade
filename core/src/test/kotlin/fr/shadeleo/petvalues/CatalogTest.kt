package fr.shadeleo.petvalues

import kotlinx.serialization.json.Json
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.*

/** Vérifie la reconnaissance si les images sont présentes (elles ne sont jamais publiées). */
class CatalogTest {
    private fun frame(name: String): Frame {
        val image = ImageIO.read(javaClass.getResource("/$name.png"))
        return Frame(image.width, image.height, image.getRGB(0, 0, image.width, image.height, null, 0, image.width))
    }

    private val expected = mapOf(
        "inventaire-gris" to List(4) { "Stray Cat Dragon" } + listOf("Black Chow-Chow", "Blue Betta Fish", "Blue Whale", "Christmas Spirit"),
        "trade-bulles" to listOf("Stray Cat Dragon", "Caramelgeist"),
    )

    @Test fun reconnaissance() {
        val folder = File("../images-pets")
        if (!folder.exists()) return
        val index = Json.decodeFromString<Map<String, String>>(folder.resolve("index.json").readText())
        val catalog = Catalog(index.map { (name, file) -> CatalogImage(name, ImageIO.read(folder.resolve(file)).getRGB(0, 0, 72, 72, null, 0, 72), name.substringBefore('/', PETS)) })
        for (name in listOf("inventaire-gris", "inventaire-chapeau", "trade-bulles", "trade-accepte", "trade", "inventaire")) {
            val f = frame(name)
            // Dans un trade tout est possible ; dans le sac, l'onglet limite la recherche.
            val types = (detectScreen(f) as? GameScreen.Inventory)?.types
            val slots = when (val s = detectScreen(f)!!) { is GameScreen.Trade -> s.left + s.right; is GameScreen.Inventory -> s.slots }
            val results = mutableListOf<String?>()
            for (s in slots) {
                val start = System.nanoTime()
                val near = catalog.nearest(f, s.box, 3, types)
                val ms = (System.nanoTime() - start) / 1_000_000
                val found = catalog.match(f, s.box, types)!!
                results.add(if (found.second) found.first else null)
                println("$name ${s.box.x},${s.box.y} ${if (found.second) found.first else "?"} | " + near.joinToString { "${it.id} %.1f".format(it.score) } + " | $ms ms")
            }
            val wanted = expected[name]
            if (wanted != null) assertEquals<List<String?>>(wanted, results, name)
        }
    }

    /** Chaque objet, dessiné comme dans une case du jeu : il doit être retrouvé, ou rester « ? », jamais confondu. */
    @Test fun objetsJamaisConfondus() {
        val folder = File("../images-pets")
        if (!folder.exists()) return
        val index = catalogIndex(folder.resolve("index.json").readText())
        val images = index.map { (name, file) -> CatalogImage(name, ImageIO.read(folder.resolve(file)).getRGB(0, 0, 72, 72, null, 0, 72), name.substringBefore('/', PETS)) }
        val catalog = Catalog(images)
        val sample = images.filter { it.type != PETS }.filterIndexed { i, _ -> i % 3 == 0 }
        val results = sample.parallelStream().map { image ->
            val tile = java.awt.image.BufferedImage(152, 152, java.awt.image.BufferedImage.TYPE_INT_RGB)
            val picture = java.awt.image.BufferedImage(72, 72, java.awt.image.BufferedImage.TYPE_INT_ARGB).apply { setRGB(0, 0, 72, 72, image.pixels, 0, 72) }
            tile.createGraphics().apply {
                color = java.awt.Color(250, 250, 250); fillRect(0, 0, 152, 152)
                setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR)
                drawImage(picture, 10, 9, 134, 134, null); dispose()
            }
            val f = Frame(152, 152, tile.getRGB(0, 0, 152, 152, null, 0, 152))
            Triple(image.id, catalog.match(f, Box(0, 0, 152, 152), setOf(image.type)), catalog.match(f, Box(0, 0, 152, 152)))
        }.toList()
        val tab = results.count { it.second?.second == true }; val all = results.count { it.third?.second == true }
        println("objets reconnus : $tab dans leur onglet, $all dans un trade, sur ${results.size}")
        val wrong = results.filter { (id, a, b) -> a?.second == true && a.first != id || b?.second == true && b.first != id }
        assertEquals(emptyList(), wrong)
        assertTrue(tab > results.size * 0.7, "$tab")
    }
}

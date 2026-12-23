package fr.shadeleo.petvalues

import kotlinx.serialization.json.Json
import java.awt.Color
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.DataInputStream
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import javax.imageio.ImageIO
import kotlin.test.*

/** Chaque objet de la base, dessiné dans une case comme en jeu : combien sont reconnus, et aucun ne doit être confondu. */
class AllObjectsTest {
    private val folder = File("../images-pets")
    private val tabs = listOf(setOf("pet wear"), setOf("strollers"), setOf("food", "other"), setOf("vehicles"), setOf("toys", "other"), setOf("gifts", "eggs", "other"), setOf("stickers"))

    private fun tile(image: CatalogImage, gold: Boolean): Frame {
        val out = BufferedImage(152, 152, BufferedImage.TYPE_INT_RGB)
        out.createGraphics().apply {
            setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
            color = if (gold) Color(255, 205, 90) else Color.WHITE; fillRect(0, 0, 152, 152)
            drawImage(BufferedImage(72, 72, BufferedImage.TYPE_INT_ARGB).apply { setRGB(0, 0, 72, 72, image.pixels, 0, 72) }, 9, 9, 134, 134, null)
            color = Color(0x3A3A3A); fillRect(0, 0, 46, 28) // « x12 »
            color = Color(LABEL_EDGE); fillRect(4, 105, 55, 42) // notre étiquette
            dispose()
        }
        return Frame(152, 152, out.getRGB(0, 0, 152, 152, null, 0, 152))
    }

    @Test fun tousLesObjets() {
        if (!folder.exists()) return
        val images = catalogIndex(folder.resolve("index.json").readText()).map { (id, file) -> CatalogImage(id, ImageIO.read(folder.resolve(file)).getRGB(0, 0, 72, 72, null, 0, 72), id.substringBefore('/', PETS)) }
        val catalog = Catalog(images)
        val values = Json.decodeFromString<PetDatabase>(File("../pet.bd").readText()).pets.associate { p -> p.id to p.values.firstOrNull { it.system == ValueSystem.SHARK }?.value }
        val wrong = AtomicInteger()
        val lost = java.util.concurrent.ConcurrentLinkedQueue<String>()
        for (types in tabs) {
            val mine = images.filter { it.type in types }
            val start = System.nanoTime()
            for (image in mine.take(20)) catalog.nearest(tile(image, false), Box(0, 0, 152, 152), 8, types)
            println("TEMPS par objet ${(System.nanoTime() - start) / 20_000_000} ms")
            val seen = mine.withIndex().toList().parallelStream().map { (i, image) ->
                val frame = tile(image, i % 5 == 0)
                val look = catalog.look(frame, Box(0, 0, 152, 152), types)
                val state = when {
                    look == null -> "vide"
                    look.sure && look.first == image.id -> "sûr"
                    look.sure -> "FAUX".also { wrong.incrementAndGet(); println("FAUX ${image.id} -> ${look.first} ${catalog.nearest(frame, Box(0, 0, 152, 152), 4, types)} doré ${i % 5 == 0}") }
                    look.good && look.rivals.map { values[it] }.distinct().size == 1 -> "jumeaux"
                    look.good -> "hésite"
                    else -> "loin"
                }
                val near = if (state in setOf("loin", "hésite", "vide")) catalog.nearest(frame, Box(0, 0, 152, 152), 3, types).map { "${it.id.substringAfter('/')} ${it.score.toInt()}${if (it.vague) " flou" else ""}" } else emptyList()
                // Comme si cet objet manquait dans la base : il ne doit pas être pris pour un autre.
                val absent = catalog.look(frame, Box(0, 0, 152, 152), types, image.id)
                if (absent?.sure == true) { lost += "${image.id} -> ${absent.first} ${values[image.id]} -> ${values[absent.first]}" }
                Triple(state, image.id, near)
            }.toList()
            println("TOUS $types : ${seen.groupingBy { it.first }.eachCount()}")
            seen.filter { it.first !in setOf("sûr", "jumeaux") }.take(14).forEach { println("    ${it.first} ${it.second} ${it.third}") }
        }
        println("ABSENTS pris pour un autre : ${lost.size}"); lost.sorted().filterIndexed { i, _ -> i % 6 == 0 }.forEach { println("        $it") }
        val real = File(System.getProperty("user.home"), "ValuesAdoptMe/donnees/images-vues.bin")
        if (real.exists()) DataInputStream(real.inputStream().buffered()).use { input ->
            input.readInt()
            repeat(input.readInt()) {
                val types = input.readUTF().ifEmpty { null }?.split('|')?.toSet(); val id = input.readUTF(); input.readByte()
                val b = input.readNBytes(1728)
                if (types != null && PETS in types) return@repeat
                fun at(i: Int) = b[i].toInt() and 255
                val frame = Frame(24, 24, IntArray(576) { (at(it * 3) shl 16) or (at(it * 3 + 1) shl 8) or at(it * 3 + 2) })
                val near = catalog.nearest(frame, Box(0, 0, 24, 24), 3, types); val all = catalog.nearest(frame, Box(0, 0, 24, 24), 2, null)
                val look = catalog.look(frame, Box(0, 0, 24, 24), types)
                println("REEL $id $types sûr=${look?.sure} bon=${look?.good} rivaux=${look?.rivals} ${near.map { it.id + " " + it.score.toInt() }} partout ${all.map { it.id + " " + it.score.toInt() }}")
            }
        }
        assertEquals(0, wrong.get())
    }
}

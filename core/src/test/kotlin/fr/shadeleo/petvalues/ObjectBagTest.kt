package fr.shadeleo.petvalues

import java.awt.Color
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.*

/** Les autres onglets du sac, reconstitués avec les vraies images des objets : rien ne clignote, rien n'est confondu. */
class ObjectBagTest {
    @Test fun ongletsStables() {
        val folder = File("../images-pets")
        if (!folder.exists()) return
        val index = catalogIndex(folder.resolve("index.json").readText())
        val images = index.map { (id, file) -> CatalogImage(id, ImageIO.read(folder.resolve(file)).getRGB(0, 0, 72, 72, null, 0, 72), id.substringBefore('/', PETS)) }
        val catalog = Catalog(images)
        val ids = images.map { it.id }.withIndex().associate { (i, id) -> id to i + 1.0 }
        val database = PetDatabase("test", 0, images.map { PetEntry(it.id, it.id, type = it.type, values = listOf(VariantValue(system = ValueSystem.SHARK, value = ids.getValue(it.id)))) })
        val appraiser = Appraiser(database, PetLibrary(emptyList()), catalog = catalog)
        val start = ScrollingBag.frame(0)
        val grid = (detectScreen(start) as GameScreen.Inventory).grid!!
        val tabs = listOf(setOf("pet wear"), setOf("strollers"), setOf("food", "other"), setOf("vehicles"), setOf("toys", "other"), setOf("gifts", "eggs", "other"), setOf("stickers"))
        val problems = tabs.parallelStream().map { types ->
            val mine = images.filter { it.type in types }.let { all -> all.filterIndexed { i, _ -> i % maxOf(1, all.size / 40) == 0 }.take(40) }
            val strip = BufferedImage(652, 160 * 10 + 8, BufferedImage.TYPE_INT_RGB)
            strip.createGraphics().apply {
                color = Color(start.pixels[113 * start.width + 308]); fillRect(0, 0, 652, strip.height)
                setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
                setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
                mine.forEachIndexed { i, image ->
                    val x = 7 + i % 4 * 160; val y = 6 + i / 4 * 160
                    color = if (i % 5 == 0) Color(255, 205, 90) else Color.WHITE
                    fillRoundRect(x, y, 152, 152, 16, 16)
                    val picture = BufferedImage(72, 72, BufferedImage.TYPE_INT_ARGB).apply { setRGB(0, 0, 72, 72, image.pixels, 0, 72) }
                    drawImage(picture, x + 9, y + 9, 134, 134, null)
                }
                dispose()
            }
            val reader = GridReader(appraiser, types)
            val firstY = 118
            val valued = mutableSetOf<Int>(); val last = arrayOfNulls<Double>(40); val here0 = arrayOfNulls<Double>(40)
            var gone = 0; var wrong = 0; var shown = 0; val examples = sortedSetOf<String>()
            val moves = List(4) { 0 } + (0..900 step 13) + List(4) { 900 } + (900 downTo 0 step 31) + List(4) { 0 } + (0..40 step 2) + List(4) { 40 }
            for ((step, scroll) in moves.withIndex()) {
                val picture = ScrollingBag.picture(0)
                picture.createGraphics().apply {
                    setClip(306, 112, 652, 510); drawImage(strip, 306, 112 - scroll, null)
                    if (step % 7 == 3) { color = Color(0, 0, 0, 40); fillRect(grid.columns[step % 4], 200, 152, 90) } // survol
                    dispose()
                }
                val labels = reader.read(ScrollingBag.frame(picture), grid)
                val here = labels.associateBy { Math.round((it.box.y + scroll - firstY) / 160.0).toInt() * 4 + grid.columns.indexOf(it.box.x) }
                for ((i, image) in mine.withIndex()) {
                    last[i] = here0[i]; here0[i] = here[i]?.value
                    val y = firstY + i / 4 * 160 - scroll
                    if (y < 118 || y + 152 > 610) continue
                    val label = here[i]
                    if (label?.value != null) {
                        shown++
                        if (label.value != ids.getValue(image.id)) { wrong++; examples += "FAUX ${image.id} -> ${label.pet} ${catalog.look(ScrollingBag.frame(picture), label.box, types)?.let { l -> l.first + l.sure + l.rivals }} ${catalog.nearest(ScrollingBag.frame(picture), label.box, 4, types)} étape $step y $y colonne ${i % 4} avant ${last[i]}" } else valued += i
                    } else if (i in valued) { gone++; examples += "PARTI ${image.id} étape $step y $y colonne ${i % 4} survol ${step % 7 == 3 && step % 4 == i % 4} avant ${last[i]}" }
                }
            }
            println("OBJETS $types : ${valued.size}/${mine.size} reconnus, $shown affichés, $gone disparitions, $wrong faux ${examples.take(6)}")
            gone + wrong
        }.toList()
        assertEquals(0, problems.sum())
    }
}

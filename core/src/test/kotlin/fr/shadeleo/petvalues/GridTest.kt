package fr.shadeleo.petvalues

import java.awt.BasicStroke
import java.awt.image.BufferedImage
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.test.*

/** Vrai sac dont on fait défiler les deux premières lignes, répétées trois fois. */
object ScrollingBag {
    private val image: BufferedImage = ImageIO.read(javaClass.getResource("/inventaire-gris.png"))
    fun picture(scroll: Int): BufferedImage {
        val out = BufferedImage(image.width, image.height, BufferedImage.TYPE_INT_RGB)
        val g = out.createGraphics()
        g.drawImage(image, 0, 0, null)
        g.setClip(306, 112, 652, 510)
        g.color = java.awt.Color(image.getRGB(308, 113)); g.fillRect(306, 112, 652, 510)
        for (n in 0..3) g.drawImage(image.getSubimage(306, 114, 652, 320), 306, 114 + n * 320 - scroll, null)
        g.dispose()
        return out
    }
    /** La fiche du jeu, posée sur le sac à côté de la souris. */
    fun withCard(scroll: Int, x: Int, y: Int) = picture(scroll).apply {
        createGraphics().apply { drawImage(image.getSubimage(698, 440, 440, 240), x, y, null); dispose() }
    }
    fun frame(scroll: Int) = frame(picture(scroll))
    fun frame(picture: BufferedImage) = picture.let { Frame(it.width, it.height, it.getRGB(0, 0, it.width, it.height, null, 0, it.width)) }
}

class GridTest {
    @Test fun lesEtiquettesSuiventLeDefilement() {
        val start = ScrollingBag.frame(0)
        val grid = assertNotNull(assertIs<GameScreen.Inventory>(detectScreen(start)).grid)
        assertEquals(4, grid.columns.size)
        val blank = Appraiser(null, PetLibrary(emptyList()))
        // Dragon = 1, chien = 2, poisson = 3
        val pets = listOf(2 to 0, 2 to 1, 3 to 1).mapIndexed { i, (col, row) ->
            val box = Box(grid.columns[col], grid.tiles(start).filter { it.box.x == grid.columns[col] }[row].box.y, grid.size, grid.size)
            PetEntry("$i", "$i", values = listOf(VariantValue(system = ValueSystem.SHARK, value = i + 1.0))) to blank.appraise(start, box).print!!
        }
        val appraiser = Appraiser(PetDatabase("test", 0, pets.map { it.first }), PetLibrary(pets.map { it.first.id to it.second }))
        val reader = GridReader(appraiser)
        // Ordre par colonne : ligne A = (+, vide, dragon, dragon), ligne B = (dragon, dragon, chien, poisson)
        val rowA = listOf(null, null, 1.0, 1.0)
        val rowB = listOf(1.0, 1.0, 2.0, 3.0)
        val yA = grid.tiles(start).filter { it.box.x == grid.columns[2] }[0].box.y
        repeat(2) { reader.read(start, grid) }
        var time = 0L
        val steps = (0..300 step 7).toList()
        for (scroll in steps) {
            val frame = ScrollingBag.frame(scroll)
            val t = System.nanoTime()
            val labels = reader.read(frame, grid)
            time += System.nanoTime() - t
            assertTrue(labels.size >= 6, "défilement $scroll : ${labels.size} étiquettes")
            for (label in labels) {
                val row = Math.round((label.box.y + scroll - yA) / 160.0).toInt()
                assertTrue(abs(label.box.y - (yA + row * 160 - scroll)) <= 3, "défilement $scroll : ${label.box}")
                val expected = (if (row % 2 == 0) rowA else rowB)[grid.columns.indexOf(label.box.x)]
                assertEquals(expected, label.value, "défilement $scroll, ${label.box}")
            }
        }
        println("lecture en défilement : %.1f ms par image".format(time / 1e6 / steps.size))
    }

    @Test fun caseQuiDepasseDeLImage() { // la capture commence au bord du sac
        val full = ScrollingBag.frame(90)
        val cut = Frame(full.width, full.height - 100, full.pixels.copyOfRange(100 * full.width, full.pixels.size))
        val grid = (detectScreen(ScrollingBag.frame(0)) as GameScreen.Inventory).grid!!.moved(0, -100)
        assertTrue(grid.tiles(cut).any { it.box.y < 0 })
        GridReader(Appraiser(null, PetLibrary(emptyList()))).read(cut, grid)
    }

    @Test fun uneFicheNEffacePasLesValues() {
        val start = ScrollingBag.frame(0)
        val grid = (detectScreen(start) as GameScreen.Inventory).grid!!
        val blank = Appraiser(null, PetLibrary(emptyList()))
        val pets = listOf(2 to 0, 2 to 1, 3 to 1).mapIndexed { i, (col, row) ->
            val box = Box(grid.columns[col], grid.tiles(start).filter { it.box.x == grid.columns[col] }[row].box.y, grid.size, grid.size)
            PetEntry("$i", "$i", values = listOf(VariantValue(system = ValueSystem.SHARK, value = i + 1.0))) to blank.appraise(start, box).print!!
        }
        val reader = GridReader(Appraiser(PetDatabase("test", 0, pets.map { it.first }), PetLibrary(pets.map { it.first.id to it.second })))
        repeat(2) { reader.read(start, grid) }
        val yA = grid.tiles(start).first { it.box.x == grid.columns[2] }.box.y
        val rowA = listOf(null, null, 1.0, 1.0); val rowB = listOf(1.0, 1.0, 2.0, 3.0)
        var labels = 0; var wanted = 0
        for (scroll in 0..300 step 11) for ((x, y) in listOf(560 to 230, 400 to 350, 740 to 300)) {
            val card = Box(x, y, 440, 240)
            val found = reader.read(ScrollingBag.frame(ScrollingBag.withCard(scroll, x, y)), grid)
            for (label in found) {
                val row = Math.round((label.box.y + scroll - yA) / 160.0).toInt()
                val expected = (if (row % 2 == 0) rowA else rowB)[grid.columns.indexOf(label.box.x)]
                assertEquals(expected, label.value, "défilement $scroll, fiche $x,$y, ${label.box}")
                assertTrue(abs(label.box.y - (yA + row * 160 - scroll)) <= 3)
            }
            labels += found.size
            // Cases entières et entièrement découvertes : elles doivent toutes avoir leur value.
            for (row in 0..6) for (col in 0..3) {
                val box = Box(grid.columns[col], yA + row * 160 - scroll, 152, 152)
                val value = (if (row % 2 == 0) rowA else rowB)[col]
                if (value == null || box.y < grid.zone.y || box.bottom > 600) continue
                if (box.x < card.right && box.right > card.x && box.y < card.bottom && box.bottom > card.y) continue
                wanted++
                assertTrue(found.any { it.box.x == box.x && abs(it.box.y - box.y) <= 3 }, "défilement $scroll, fiche $x,$y : $box")
            }
        }
        println("avec une fiche : $labels étiquettes, $wanted cases découvertes")
    }

    @Test fun ongletCacheOuChange() {
        val picture = ScrollingBag.picture(0)
        val grid = (detectScreen(ScrollingBag.frame(picture)) as GameScreen.Inventory).grid!!
        assertEquals(Grid.Tab.OPEN, grid.tab(ScrollingBag.frame(picture)))
        fun painted(color: Int) = ScrollingBag.picture(0).apply {
            createGraphics().apply { this.color = java.awt.Color(color); fillRect(grid.active.x, grid.active.y, grid.active.width, grid.active.height); dispose() }
        }.let { grid.tab(ScrollingBag.frame(it)) }
        assertEquals(Grid.Tab.CHANGED, painted(0x4CC552)); assertEquals(Grid.Tab.HIDDEN, painted(0xFAFAFA))
    }

    /** Le même sac avec un autre bouton orange : l'app sait quelle catégorie est ouverte. */
    @Test fun chaqueOngletASaCategorie() {
        assertEquals(setOf(PETS, "eggs"), (detectScreen(ScrollingBag.frame(0)) as GameScreen.Inventory).types)
        val expected = mapOf((0 to 1) to "pet wear", (1 to 1) to "strollers", (0 to 2) to "food", (1 to 2) to "vehicles",
            (0 to 3) to "toys", (1 to 3) to "gifts", (0 to 4) to "stickers", (0 to 0) to null, (1 to 4) to null)
        for ((place, type) in expected) {
            val picture = ScrollingBag.picture(0)
            fun swap(x: Int, y: Int, test: (Int) -> Boolean, color: Int) {
                for (j in y until y + 84) for (i in x until x + 118) if (test(picture.getRGB(i, j))) picture.setRGB(i, j, color)
            }
            swap(171, 166, ::isOrange, 0xFF4CC552.toInt())
            swap(45 + place.first * 126, 166 + place.second * 92, ::isGreen, 0xFFFA9420.toInt())
            val screen = assertIs<GameScreen.Inventory>(detectScreen(ScrollingBag.frame(picture)), "$place")
            assertEquals(type, screen.types?.first(), "$place"); assertFalse(screen.petsTab)
        }
    }

    private fun known(start: Frame, grid: Grid): Appraiser {
        val blank = Appraiser(null, PetLibrary(emptyList()))
        val pets = listOf(2 to 0, 2 to 1, 3 to 1).mapIndexed { i, (col, row) ->
            val box = Box(grid.columns[col], grid.tiles(start).filter { it.box.x == grid.columns[col] }[row].box.y, grid.size, grid.size)
            PetEntry("$i", "$i", values = listOf(VariantValue(system = ValueSystem.SHARK, value = i + 1.0))) to blank.appraise(start, box).print!!
        }
        return Appraiser(PetDatabase("test", 0, pets.map { it.first }), PetLibrary(pets.map { it.first.id to it.second }))
    }

    /** La fiche suit la souris partout, un pet s'assombrit au survol, les réglages changent : rien ne doit bouger. */
    @Test fun aucunClignotementQuandRienNeDefile() {
        val start = ScrollingBag.frame(0)
        val grid = (detectScreen(start) as GameScreen.Inventory).grid!!
        val late = ArrayDeque<Runnable>()
        val reader = GridReader(known(start, grid), worker = { late += it })
        repeat(4) { reader.read(start, grid); while (late.isNotEmpty()) late.removeFirst().run() }
        val expected = reader.read(start, grid).associate { it.box to it.value }
        assertTrue(expected.size >= 8 && expected.values.none { it == null }, "$expected")
        for (step in 0..60) {
            val picture = ScrollingBag.withCard(0, 250 + step * 11, 120 + step * 37 % 400)
            picture.createGraphics().apply { // case survolée
                color = java.awt.Color(0, 0, 0, 90); fillRect(grid.columns[step % 4], 118 + step / 4 % 3 * 160, 152, 152); dispose()
            }
            if (step == 20) reader.use(known(start, grid)) // « recharger » : tout est relu
            val now = reader.read(ScrollingBag.frame(picture), grid).associate { it.box to it.value }
            assertEquals(expected, now, "image $step")
            if (step % 5 == 0) while (late.isNotEmpty()) late.removeFirst().run()
        }
    }

    /** Pendant un trade, nos bordures sont dessinées sur les cases, avec une image de retard. */
    @Test fun lesBorduresNeGenentPasLeDefilement() {
        val start = ScrollingBag.frame(0)
        val grid = (detectScreen(start) as GameScreen.Inventory).grid!!
        val reader = GridReader(known(start, grid))
        repeat(3) { reader.read(start, grid) }
        val yA = grid.tiles(start).first { it.box.x == grid.columns[2] }.box.y
        val rowA = listOf(null, null, 1.0, 1.0); val rowB = listOf(1.0, 1.0, 2.0, 3.0)
        var drawn = emptyList<SlotValue>()
        val moves = (0..300 step 7) + List(3) { 301 } + (300 downTo 0 step 23) + List(3) { 0 } + (1..12) + List(3) { 12 }
        for ((i, scroll) in moves.withIndex()) {
            val picture = ScrollingBag.picture(scroll)
            val g = picture.createGraphics()
            g.setClip(grid.zone.x, grid.zone.y, grid.zone.width, grid.zone.height)
            g.stroke = BasicStroke(6f)
            for (slot in drawn) {
                val value = slot.value ?: continue // une roue n'a pas de bordure
                g.color = java.awt.Color(if (value < 2) FITS_COLOR else TOO_MUCH_COLOR)
                g.drawRoundRect(slot.box.x + 3, slot.box.y + 3, 146, 146, 18, 18)
            }
            g.dispose()
            drawn = reader.read(ScrollingBag.frame(picture), grid)
            assertTrue(drawn.size >= 6, "image $i, défilement $scroll : ${drawn.size}")
            val settled = i > 1 && moves[i - 1] == scroll && moves[i - 2] == scroll
            for (label in drawn) {
                val row = Math.round((label.box.y + scroll - yA) / 160.0).toInt()
                assertTrue(abs(label.box.y - (yA + row * 160 - scroll)) <= if (settled) 2 else 7, "image $i, défilement $scroll : ${label.box}, attendu ${yA + row * 160 - scroll}")
                assertEquals((if (row % 2 == 0) rowA else rowB)[grid.columns.indexOf(label.box.x)], label.value, "image $i, défilement $scroll, ${label.box}")
            }
        }
    }
}

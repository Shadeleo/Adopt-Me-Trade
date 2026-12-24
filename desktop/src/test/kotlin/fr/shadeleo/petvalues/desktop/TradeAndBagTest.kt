package fr.shadeleo.petvalues.desktop

import fr.shadeleo.petvalues.*
import fr.shadeleo.petvalues.Box
import java.awt.Color
import java.awt.Rectangle
import java.awt.Robot
import java.awt.image.BufferedImage
import java.awt.image.DataBufferInt
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.*

/** Un trade, puis l'inventaire par-dessus, puis le trade : la vraie boucle de lecture sur un écran simulé, sans rien afficher. */
class TradeAndBagTest {
    private class FakeScreen : ScreenArea(Robot(), Rectangle(0, 0, 1920, 1080), 1.0) {
        @Volatile var image = BufferedImage(1920, 1080, BufferedImage.TYPE_INT_RGB); private set
        @Volatile private var serial = 1L
        fun show(next: BufferedImage) { image = next; serial++ }
        override fun waitChange(ms: Int): Long { Thread.sleep(ms.toLong()); return serial }
        override fun capture(zone: Rectangle): Frame {
            val all = (image.raster.dataBuffer as DataBufferInt).data
            val out = IntArray(zone.width * zone.height)
            for (y in 0 until zone.height) System.arraycopy(all, (zone.y + y) * 1920 + zone.x, out, y * zone.width, zone.width)
            return Frame(zone.width, zone.height, out)
        }
    }

    private fun load(name: String) = ImageIO.read(File("../core/src/test/resources/$name.png"))
    private fun scene(vararg parts: Triple<BufferedImage, Int, Int>) = BufferedImage(1920, 1080, BufferedImage.TYPE_INT_RGB).apply {
        createGraphics().apply { color = Color(90, 140, 190); fillRect(0, 0, 1920, 1080); parts.forEach { (i, x, y) -> drawImage(i, x, y, null) }; dispose() }
    }

    @Test fun leTradeSurvitAuSac() {
        val database = DatabaseStore(File("../pet.bd").toPath()).load()?.withFrost() ?: return
        val images = loadPictures(File("../images-pets").toPath()) ?: return
        val original = load("trade-accepte")
        // Les deux pets échangés : je donne 1,75 contre 0,6, donc je perds.
        val trade = BufferedImage(original.width, original.height, BufferedImage.TYPE_INT_RGB).apply {
            createGraphics().apply {
                drawImage(original, 0, 0, null)
                drawImage(original.getSubimage(762, 85, 152, 152), 46, 85, null); drawImage(original.getSubimage(46, 85, 152, 152), 762, 85, null); dispose()
            }
        }
        val bag = load("inventaire-chapeau"); val vehicles = load("sac-vehicules")
        val screen = FakeScreen(); screen.show(scene(Triple(trade, 300, 250)))
        val memory = TradeMemory(); val spot = BannerSpot()
        val appraiser = Appraiser(database, PetLibrary(emptyList()), catalog = Catalog(images.values.toList()))
        var last: Reading? = null; var waiting: Reading? = null; var place: Box? = null
        val problems = java.util.concurrent.ConcurrentLinkedQueue<String>()
        val scanner = LiveScanner({ appraiser }, { listOf(screen) }, { true }, watching = { memory.waiting }) { _, reading ->
            last = reading
            waiting = memory.update(reading, System.nanoTime() / 1_000_000)
            place = null
            if (reading != null && (reading.trade != null || waiting != null)) {
                val where = spot.update(reading, waiting)
                place = bannerPlace(where.trade, Box(0, 0, 1920, 1080), where.bag)
                place?.let { if (it.bottom > where.trade.y || waiting != null && it.bottom > reading.area.y) problems += "bandeau $it sur $where" }
            }
            val told = waiting ?: reading?.takeIf { it.trade != null && !it.settling }
            if (told != null && told.labels.any { it.value == null }) problems += "value perdue : ${told.labels.map { it.pet to it.value }}"
        }
        fun until(what: String, limit: Long, ok: () -> Boolean): Long {
            val start = System.nanoTime()
            while (!ok()) { if (System.nanoTime() - start > limit * 1_000_000) fail("$what : ${last?.labels?.map { it.pet to it.value }} $waiting"); Thread.sleep(5) }
            return ((System.nanoTime() - start) / 1_000_000).also { println("SIMULE $what en $it ms") }
        }
        fun ready() = last?.trade != null && last!!.labels.size == 2 && last!!.labels.none { it.value == null }
        try {
            scanner.start()
            until("trade lu", 4000, ::ready)
            assertEquals(Verdict.LOSE, last!!.trade!!.verdict)
            assertEquals(listOf(Fit.BAD, null), last!!.labels.map { last!!.fit(it, null) }, "mon pet est entouré de rouge")
            assertNotNull(place, "le bandeau a la place au-dessus")
            Thread.sleep(3000) // rien ne bouge
            for ((name, over, x) in listOf(Triple("sac qui cache un bout du trade", bag, 700), Triple("sac par-dessus tout", bag, 250))) {
                val y = 330
                screen.show(scene(Triple(trade, 300, 250), Triple(over, x, y)))
                until(name, 4000) { waiting != null && last!!.labels.count { it.value != null } >= 6 }
                fun check(step: String) {
                    val now = assertNotNull(waiting, "$name, $step : trade oublié")
                    assertEquals(listOf(1.75, 0.6), now.labels.map { it.value }, "$name, $step")
                    assertTrue(last!!.labels.filter { it.value != null }.all { last!!.fit(it, now.room()) == Fit.BAD }, "$name, $step : bordures rouges")
                }
                check("ouverture")
                Thread.sleep(3500) // plus que le délai d'oubli, sans rien bouger
                screen.show(scene(Triple(trade, 300, 250), Triple(vehicles, x, y)))
                Thread.sleep(900); check("après une pause et un autre onglet")
                screen.show(scene(Triple(trade, 300, 250)))
                until("retour au trade", 2500, ::ready)
            }
            assertEquals(emptyList(), problems.distinct())
        } finally { scanner.stop() }
    }
}

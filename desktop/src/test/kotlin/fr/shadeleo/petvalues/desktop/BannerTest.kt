package fr.shadeleo.petvalues.desktop

import fr.shadeleo.petvalues.*
import java.awt.Rectangle
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.*

class BannerTest {
    private val screen = Rectangle(0, 0, 1440, 900)

    @Test fun jamaisSurLesCasesNiHorsDeLEcran() {
        for (y in 0..500 step 7) {
            val trade = Rectangle(400, y, 610, 252)
            val place = bannerPlace(trade, screen) ?: continue
            assertTrue(screen.contains(place) && place.maxY <= trade.y, "$y : $place")
        }
        assertNull(bannerPlace(Rectangle(400, 30, 610, 252), screen))
        assertEquals(Rectangle(400, 306 - 51 - 92, 600, 92), bannerPlace(Rectangle(400, 306, 600, 252), screen)!!.also { println(it) }.let { Rectangle(it.x, it.y, it.width, it.height) })
    }

    @Test fun images() {
        val win = TradeSummary(Verdict.WIN, "Tu gagnes", "25 (21 %)", "95", "120", "oui", "", 95 / 215.0, 25.0, mineTotal = 95.0, theirTotal = 120.0)
        val lose = TradeSummary(Verdict.LOSE, "Tu perds", "", "2 743,25", "1 508,75", "oui", "", 0.645, -1234.5, mineTotal = 2743.25, theirTotal = 1508.75)
        val fair = TradeSummary(Verdict.FAIR, "Équitable", "", "100", "102", "oui", "", 0.495, 2.0, mineTotal = 100.0, theirTotal = 102.0)
        val part = TradeSummary(Verdict.INCOMPLETE, "Incomplet", "", "120", "95 + ?", "", "", null, unknown = 1)
        val all = listOf(win to null, lose to null, fair to null, part to null, lose to "L'autre a retiré Shadow Dragon Mega Fly Ride")
        val out = BufferedImage(1240, all.size * 200 + 260, BufferedImage.TYPE_INT_RGB)
        val g = out.createGraphics()
        g.color = java.awt.Color(120, 160, 200); g.fillRect(0, 0, out.width, out.height)
        g.translate(10, 10)
        all.forEach { (s, alert) -> drawBanner(g, 1220, 187, s, alert); g.translate(0, 200) }
        drawBanner(g, 1220, 114, win, null); g.translate(0, 128); drawBanner(g, 1220, 114, lose, "L'autre a retiré Shadow Dragon Mega Fly Ride")
        g.dispose()
        File("build/popup").mkdirs()
        ImageIO.write(out, "png", File("build/popup/bandeau.png"))
    }
}

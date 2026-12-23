package fr.shadeleo.petvalues.desktop

import fr.shadeleo.petvalues.*
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

/** Outil de réglage, jamais lancé par les tests : garde quelques images du sac ouvert sur les onglets d'objets. */
object Watch {
    @JvmStatic fun main(args: Array<String>) {
        val folder = File(args[0]).apply { mkdirs() }
        val area = allScreens().first()
        val until = System.nanoTime() + args[1].toLong() * 1_000_000_000
        val saved = mutableMapOf<Set<String>?, Int>()
        while (System.nanoTime() < until) {
            Thread.sleep(700)
            if (!robloxIsRunningCached()) continue
            val frame = area.capture()
            val bag = detectScreen(frame.halved()) as? GameScreen.Inventory ?: continue
            if (bag.petsTab || (saved[bag.types] ?: 0) >= 5) continue
            val n = saved.merge(bag.types, 1, Int::plus)
            val x = maxOf(0, bag.area.x * 2 - 40); val y = maxOf(0, bag.area.y * 2 - 100)
            val w = minOf(frame.width - x, bag.area.width * 2 + 80); val h = minOf(frame.height - y, bag.area.height * 2 + 160)
            val out = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
            for (row in 0 until h) out.setRGB(0, row, w, 1, frame.pixels, (y + row) * frame.width + x, frame.width)
            ImageIO.write(out, "png", File(folder, "${bag.types?.joinToString("-") ?: "tout"}-$n.png"))
            println("${bag.types} $n")
        }
    }
}

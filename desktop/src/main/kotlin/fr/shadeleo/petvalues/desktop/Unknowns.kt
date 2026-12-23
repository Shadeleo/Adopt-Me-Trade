package fr.shadeleo.petvalues.desktop

import fr.shadeleo.petvalues.Frame
import java.awt.image.BufferedImage
import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.ImageIO

/** Garde l'image des cases jamais reconnues, sur ce PC seulement, pour améliorer l'app. Une image par objet, 300 au plus. */
class Unknowns(private val folder: Path) {
    @Synchronized
    fun keep(tile: Frame, types: Set<String>?) {
        try {
            Files.createDirectories(folder)
            val image = BufferedImage(tile.width, tile.height, BufferedImage.TYPE_INT_RGB)
            image.setRGB(0, 0, tile.width, tile.height, tile.pixels, 0, tile.width)
            // Une empreinte grossière, à droite de notre étiquette : la même case vue deux fois ne fait qu'un fichier.
            var print = 7L
            for (y in 1..6) for (x in 3..6) {
                val c = tile.pixels[tile.height * y / 8 * tile.width + tile.width * x / 8]
                print = print * 31 + ((c shr 22 and 3) * 16 + (c shr 14 and 3) * 4 + (c shr 6 and 3))
            }
            val file = folder.resolve("${types?.sorted()?.joinToString("+")?.replace(' ', '-') ?: "tout"}-${java.lang.Long.toHexString(print)}.png")
            if (Files.exists(file) || Files.list(folder).use { it.count() } >= 300) return
            ImageIO.write(image, "png", file.toFile())
        } catch (error: java.io.IOException) {
            System.err.println("Image inconnue non gardée : $error")
        }
    }
}

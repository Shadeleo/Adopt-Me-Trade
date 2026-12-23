package fr.shadeleo.petvalues.desktop

import fr.shadeleo.petvalues.Catalog
import fr.shadeleo.petvalues.CatalogImage
import fr.shadeleo.petvalues.PETS
import fr.shadeleo.petvalues.catalogIndex
import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.ImageIO

/** Images de référence gardées sur l'appareil ; null si elles sont absentes ou abîmées. */
fun loadCatalog(folder: Path?): Catalog? = loadPictures(folder)?.let { Catalog(it.values.toList()) }

/** Les mêmes images, rangées par identifiant, pour les montrer dans le pop-up. */
fun loadPictures(folder: Path?): Map<String, CatalogImage>? = try {
    val index = folder?.resolve("index.json")
    if (index == null || !Files.exists(index)) null else {
        val names = catalogIndex(Files.readAllBytes(index).decodeToString())
        names.entries.toList().parallelStream().map { (id, file) ->
            val image = ImageIO.read(folder.resolve(file).toFile())
            // Un objet s'appelle « catégorie/nom », un pet porte seulement son nom.
            CatalogImage(id, image.getRGB(0, 0, Catalog.SIDE, Catalog.SIDE, null, 0, image.width.coerceAtLeast(Catalog.SIDE)), id.substringBefore('/', PETS))
        }.toList().associateBy { it.id }
    }
} catch (error: Exception) {
    System.err.println("Images des pets illisibles : $error")
    null
}

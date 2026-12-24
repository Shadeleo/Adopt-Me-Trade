package fr.shadeleo.petvalues.desktop

import fr.shadeleo.petvalues.CatalogImage
import fr.shadeleo.petvalues.Catalog
import java.awt.*
import java.awt.geom.AffineTransform
import java.awt.image.BufferedImage

internal fun Graphics.smooth(): Graphics2D = (create() as Graphics2D).apply {
    setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
    setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
    setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON)
    setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
    setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
}

/** Images des pets et des objets, préparées seulement quand elles servent. */
class Pictures(private val images: Map<String, CatalogImage> = emptyMap()) {
    private val ready = mutableMapOf<String, BufferedImage>()

    operator fun get(id: String?): BufferedImage? = images[id]?.let { image ->
        ready.getOrPut(image.id) {
            BufferedImage(Catalog.SIDE, Catalog.SIDE, BufferedImage.TYPE_INT_ARGB)
                .apply { setRGB(0, 0, Catalog.SIDE, Catalog.SIDE, image.pixels, 0, Catalog.SIDE) }
        }
    }
}

internal fun Graphics2D.picture(image: Image, x: Double, y: Double, size: Double) {
    drawImage(image, AffineTransform(size / image.getWidth(null), 0.0, 0.0, size / image.getHeight(null), x, y), null)
}


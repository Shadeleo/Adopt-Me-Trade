package fr.shadeleo.petvalues.desktop

import fr.shadeleo.petvalues.CatalogImage
import fr.shadeleo.petvalues.Catalog
import java.awt.*
import java.awt.geom.AffineTransform
import java.awt.geom.Ellipse2D
import java.awt.geom.Path2D
import java.awt.image.BufferedImage

internal val Night = Color(0x1D2433)
internal val Raised = Color(0x2B3448)
internal val Pale = Color(0xB4BCCB)

internal fun Graphics.smooth(): Graphics2D = (create() as Graphics2D).apply {
    setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
    setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
    setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON)
    setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
    setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
}

/** Icônes dessinées ici : elles ne dépendent d'aucune police. Chacune tient dans un carré de 24. */
enum class Icon(private val draw: Graphics2D.() -> Unit) {
    POWER({ arc(4.0, 5.0, 16.0, 120.0, 300.0); line(12, 3, 12, 11) }),
    MINUS({ line(6, 12, 18, 12) }),
    HIDE({ eye(); line(4, 20, 20, 4) }),
    RELOAD({ arc(4.0, 4.0, 16.0, 60.0, 290.0); shape(true, 15, 3, 21, 6, 16, 10) }),
    DOWNLOAD({ line(12, 4, 12, 14); shape(false, 7, 10, 12, 15, 17, 10); shape(false, 4, 16, 4, 20, 20, 20, 20, 16) }),
    EDIT({ shape(false, 4, 20, 5, 15, 16, 4, 20, 8, 9, 19, 4, 20); line(13, 7, 17, 11) }),
    CHECK({ shape(false, 4, 13, 10, 19, 20, 6) }),
    UNDO({ arc(5.0, 6.0, 14.0, 150.0, -290.0); shape(true, 3, 4, 4, 11, 10, 8) }),
    CLOSE({ line(6, 6, 18, 18); line(18, 6, 6, 18) }),
    BANNER({ draw(java.awt.geom.RoundRectangle2D.Double(3.0, 4.0, 18.0, 6.0, 4.0, 4.0)); line(5, 15, 19, 15); line(5, 19, 19, 19) }),
    PERSON({ fill(Ellipse2D.Double(7.5, 3.0, 9.0, 9.0)); fill(java.awt.geom.Arc2D.Double(3.5, 13.5, 17.0, 16.0, 0.0, 180.0, java.awt.geom.Arc2D.PIE)) }),
    PEOPLE({
        fill(Ellipse2D.Double(4.5, 5.0, 7.5, 7.5)); fill(java.awt.geom.Arc2D.Double(1.0, 14.0, 14.5, 14.0, 0.0, 180.0, java.awt.geom.Arc2D.PIE))
        fill(Ellipse2D.Double(14.0, 4.0, 6.5, 6.5)); fill(java.awt.geom.Arc2D.Double(16.5, 12.5, 7.0, 17.0, 0.0, 180.0, java.awt.geom.Arc2D.PIE))
    }),
    BAG({
        draw(java.awt.geom.RoundRectangle2D.Double(5.0, 7.0, 14.0, 14.0, 7.0, 7.0)); arc(9.0, 2.5, 6.0, 0.0, 180.0)
        draw(java.awt.geom.RoundRectangle2D.Double(8.0, 14.0, 8.0, 7.0, 2.0, 2.0)); line(9, 10, 15, 10)
    }),
    SWAP({ line(4, 8, 19, 8); shape(false, 15, 4, 19, 8, 15, 12); line(20, 16, 5, 16); shape(false, 9, 12, 5, 16, 9, 20) }),
    UP({ shape(true, 12, 4, 21, 19, 3, 19) }),
    DOWN({ shape(true, 12, 20, 21, 5, 3, 5) }),
    EQUAL({ line(5, 9, 19, 9); line(5, 15, 19, 15) }),
    WARNING({ shape(false, 12, 3, 22, 20, 2, 20, 12, 3); line(12, 9, 12, 14); fill(Ellipse2D.Double(10.8, 15.8, 2.4, 2.4)) }),
    CROWN({ shape(true, 3, 7, 8, 12, 12, 4, 16, 12, 21, 7, 19, 19, 5, 19) }),
    PAW({
        fill(Ellipse2D.Double(6.5, 11.0, 11.0, 9.5))
        for ((x, y) in listOf(2.5 to 8.5, 7.0 to 3.5, 12.6 to 3.5, 17.1 to 8.5)) fill(Ellipse2D.Double(x, y, 4.4, 5.8))
    }),
    SHARK({
        fill(Path2D.Double().apply { moveTo(4.0, 15.0); curveTo(8.0, 13.0, 9.0, 5.0, 17.0, 3.0); curveTo(14.5, 8.0, 16.0, 12.0, 20.0, 15.0); closePath() })
        draw(Path2D.Double().apply { moveTo(2.0, 19.5); curveTo(5.0, 17.0, 7.0, 17.0, 9.0, 19.0); curveTo(11.0, 21.0, 13.0, 21.0, 15.0, 19.0); curveTo(17.0, 17.0, 19.0, 17.0, 22.0, 19.5) })
    }),
    FROST({
        repeat(6) { line(12, 12, 12, 3); shape(false, 9, 4, 12, 7, 15, 4); rotate(Math.PI / 3, 12.0, 12.0) }
    });

    fun paint(graphics: Graphics2D, x: Double, y: Double, size: Double, color: Color) {
        val g = graphics.smooth()
        g.translate(x, y)
        g.scale(size / 24, size / 24)
        g.color = color
        g.stroke = BasicStroke(2.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        g.draw()
        g.dispose()
    }
}

private fun Graphics2D.line(x1: Int, y1: Int, x2: Int, y2: Int) = drawLine(x1, y1, x2, y2)
private fun Graphics2D.arc(x: Double, y: Double, size: Double, from: Double, extent: Double) =
    draw(java.awt.geom.Arc2D.Double(x, y, size, size, from, extent, java.awt.geom.Arc2D.OPEN))
private fun Graphics2D.shape(full: Boolean, vararg points: Int) {
    val path = Path2D.Double()
    points.toList().chunked(2).forEachIndexed { i, (x, y) -> if (i == 0) path.moveTo(x.toDouble(), y.toDouble()) else path.lineTo(x.toDouble(), y.toDouble()) }
    if (full) { path.closePath(); fill(path) }
    draw(path)
}
private fun Graphics2D.eye() {
    draw(Path2D.Double().apply { moveTo(2.0, 12.0); quadTo(12.0, 1.0, 22.0, 12.0); quadTo(12.0, 23.0, 2.0, 12.0) })
    draw(Ellipse2D.Double(9.0, 9.0, 6.0, 6.0))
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

/** [side] : 0 à gauche, 1 au centre, 2 à droite. Le texte rétrécit plutôt que de déborder. Renvoie sa largeur. */
internal fun Graphics2D.text(value: String, x: Double, y: Double, size: Float, color: Color, side: Int, room: Double, bold: Boolean = true): Double {
    val full = uiFont(if (bold) Font.BOLD else Font.PLAIN, size)
    val wide = getFontMetrics(full).getStringBounds(value, this).width
    font = if (wide > room) full.deriveFont((size * room / wide).toFloat()) else full
    this.color = color
    val width = minOf(wide, room)
    drawString(value, (x - width * side / 2).toFloat(), y.toFloat())
    return width
}

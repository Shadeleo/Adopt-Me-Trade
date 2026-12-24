package fr.shadeleo.petvalues.desktop

import fr.shadeleo.petvalues.*
import java.awt.MouseInfo
import java.awt.image.BufferedImage
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import javax.imageio.ImageIO

/** Un programme de Windows, par son chemin complet : un faux programme du même nom, posé ailleurs, n'est jamais lancé. */
internal fun windows(vararg path: String): String = java.nio.file.Path.of(System.getenv("SystemRoot") ?: "C:\\Windows", *path).toString()

/** Lecture de texte fournie par Windows. L'image passe directement au programme, sans fichier. */
class WindowsText : AutoCloseable {
    private var process: Process? = null
    private var output: BufferedReader? = null
    private var failures = 0

    @Synchronized
    fun read(image: BufferedImage): String? {
        if (failures >= 3) return null
        return try {
            val running = process?.takeIf { it.isAlive } ?: start()
            val png = ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray()
            running.outputStream.apply { write((Base64.getEncoder().encodeToString(png) + "\n").toByteArray()); flush() }
            val reader = output!!
            val line = CompletableFuture.supplyAsync { reader.readLine() }.get(15, TimeUnit.SECONDS) ?: error("lecture arrêtée")
            failures = 0
            String(Base64.getDecoder().decode(line.trim()), Charsets.UTF_8)
        } catch (error: Exception) {
            System.err.println("Lecture du nom impossible : $error")
            failures++
            close()
            null
        }
    }

    private fun start(): Process = ProcessBuilder(windows("System32", "WindowsPowerShell", "v1.0", "powershell.exe"), "-NoProfile", "-NonInteractive", "-Command", SCRIPT)
        .redirectError(ProcessBuilder.Redirect.DISCARD).start().also { process = it; output = it.inputStream.bufferedReader() }

    override fun close() { process?.destroy(); process = null }

    private companion object {
        // Pas de guillemets doubles : ils seraient perdus en passant par la ligne de commande.
        val SCRIPT = """
            Add-Type -AssemblyName System.Runtime.WindowsRuntime
            ${'$'}null = [Windows.Media.Ocr.OcrEngine,Windows.Foundation,ContentType=WindowsRuntime]
            ${'$'}null = [Windows.Graphics.Imaging.BitmapDecoder,Windows.Graphics,ContentType=WindowsRuntime]
            ${'$'}null = [Windows.Storage.Streams.InMemoryRandomAccessStream,Windows.Storage.Streams,ContentType=WindowsRuntime]
            ${'$'}as = ([System.WindowsRuntimeSystemExtensions].GetMethods() | Where-Object { ${'$'}_.Name -eq 'AsTask' -and ${'$'}_.GetParameters().Count -eq 1 -and ${'$'}_.GetParameters()[0].ParameterType.Name -eq 'IAsyncOperation`1' })[0]
            function Wait-Op(${'$'}op, ${'$'}type) { ${'$'}t = ${'$'}as.MakeGenericMethod(${'$'}type).Invoke(${'$'}null, @(${'$'}op)); ${'$'}t.Wait(); ${'$'}t.Result }
            ${'$'}engine = [Windows.Media.Ocr.OcrEngine]::TryCreateFromUserProfileLanguages()
            while (${'$'}null -ne (${'$'}line = [Console]::In.ReadLine())) {
                ${'$'}text = ''
                try {
                    ${'$'}bytes = [Convert]::FromBase64String(${'$'}line)
                    ${'$'}memory = New-Object Windows.Storage.Streams.InMemoryRandomAccessStream
                    ${'$'}stream = [System.IO.WindowsRuntimeStreamExtensions]::AsStreamForWrite(${'$'}memory)
                    ${'$'}stream.Write(${'$'}bytes, 0, ${'$'}bytes.Length); ${'$'}stream.Flush(); ${'$'}memory.Seek(0)
                    ${'$'}decoder = Wait-Op ([Windows.Graphics.Imaging.BitmapDecoder]::CreateAsync(${'$'}memory)) ([Windows.Graphics.Imaging.BitmapDecoder])
                    ${'$'}bitmap = Wait-Op (${'$'}decoder.GetSoftwareBitmapAsync()) ([Windows.Graphics.Imaging.SoftwareBitmap])
                    ${'$'}text = (Wait-Op (${'$'}engine.RecognizeAsync(${'$'}bitmap)) ([Windows.Media.Ocr.OcrResult])).Text
                } catch { ${'$'}text = '' }
                [Console]::Out.WriteLine([Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes([string]${'$'}text)))
            }
        """.trimIndent()
    }
}

/** L'image et le nom du pet montré par la fiche du jeu, sauf si l'image est déjà connue ou si le nom ne suffit pas. */
fun petOnCard(frame: Frame, database: PetDatabase, library: PetLibrary, catalog: Catalog? = null, onUnknown: (String, Fingerprint) -> Unit = { _, _ -> }, read: (BufferedImage) -> String?): Pair<Fingerprint, PetEntry>? {
    val card = findCard(frame) ?: return null
    val picture = Fingerprint.of(frame, card.picture)
    // La fiche s'ouvre avant que son image soit chargée : une image vide ne servirait à rien.
    if (picture.blank || library.knows(picture)) return null
    val box = card.name
    val image = BufferedImage(box.width, box.height, BufferedImage.TYPE_INT_RGB)
    for (y in 0 until box.height) image.setRGB(0, y, box.width, 1, frame.pixels, (box.y + y) * frame.width + box.x, frame.width)
    val name = read(image)?.trim()
    var found = name?.let(database::fromScreen).orEmpty()
    if (found.isEmpty()) { // les petits textes se lisent mieux agrandis
        val large = BufferedImage(box.width * 2, box.height * 2, BufferedImage.TYPE_INT_RGB)
        large.createGraphics().apply {
            setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BICUBIC)
            drawImage(image, 0, 0, large.width, large.height, null); dispose()
        }
        found = read(large)?.let(database::fromScreen).orEmpty()
    }
    // Plusieurs noms commencent pareil (« Shadow Dragon », « Shadow Dragon Ducky ») : l'image départage.
    val pet = found.singleOrNull() ?: catalog?.choose(frame, card.picture, found.map { it.id }.toSet())?.let { id -> found.first { it.id == id } }
    if (pet == null) { onUnknown(name.orEmpty(), picture); return null }
    return picture to pet
}

/** Quand la souris est sur un pet inconnu, lit son nom dans la fiche du jeu. */
class NameReader(
    private val current: () -> Pair<ScreenArea, Reading>?,
    private val database: () -> PetDatabase?,
    private val library: () -> PetLibrary,
    private val catalog: () -> Catalog?,
    /** Un nom bien lu, deux fois de suite, mais absent de la base ; avec les catégories de l'onglet ouvert. */
    private val onUnknown: (String, Fingerprint, Set<String>?) -> Unit,
    /** Place de la fiche du jeu, ou null. */
    private val onCard: (Box?) -> Unit = {},
    private val onName: (Fingerprint, PetEntry) -> Unit,
) {
    private val text = WindowsText()

    private var card: Box? = null
    private var missed: Fingerprint? = null
    private var misses = 0
    private var lastName = ""

    fun start() = Thread({
        while (true) {
            try {
                Thread.sleep(70)
                look()
            } catch (error: Exception) {
                System.err.println("Nom du pet : $error")
            }
        }
    }, "lecture-noms").apply { isDaemon = true }.start()

    private fun report(place: Box?): Boolean {
        val same = place == card
        if (!same) { card = place; onCard(place) }
        return same && place != null
    }

    private fun look() {
        val (area, reading) = current() ?: return Unit.also { report(null) }
        val pets = database() ?: return
        val mouse = MouseInfo.getPointerInfo()?.location ?: return
        val x = ((mouse.x - area.bounds.x) * area.scale).toInt()
        val y = ((mouse.y - area.bounds.y) * area.scale).toInt()
        val zone = reading.area
        if (x !in zone.x until zone.right || y !in zone.y until zone.bottom) return Unit.also { report(null) }
        // La fiche s'ouvre près de la souris et fait au plus la moitié du panneau.
        val (frame, corner) = area.capture(Box(x - zone.width * 6 / 10, y - zone.width / 3, zone.width * 12 / 10, zone.width * 2 / 3))
        val factor = if (zone.width > 800) 2 else 1
        val found = findCard(if (factor == 2) frame.halved() else frame)?.whole
        val place = found?.let { Box(it.x * factor + corner.x, it.y * factor + corner.y, it.width * factor, it.height * factor) }
        // Le nom n'est lu qu'au passage suivant : nos étiquettes ont alors quitté la fiche.
        if (!report(place)) return
        // Un pet déjà reconnu n'a pas besoin de sa fiche.
        if (reading.labels.any { it.value != null && x in it.box.x until it.box.right && y in it.box.y until it.box.bottom }) return
        petOnCard(frame, pets, library(), catalog(), { name, print ->
            // Une lecture qui échoue deux fois sur la même image n'est pas retentée sans fin.
            misses = if (missed?.let { it.distance(print) <= PetLibrary.SAME } == true) misses + 1 else 1
            missed = print
            if (name == lastName && misses <= 3 && NAME.matches(name)) onUnknown(name, print, reading.types)
            lastName = name
        }) { image -> if (misses >= 3 && missed?.let { it.distance(printOf(frame)) <= PetLibrary.SAME } == true) null else text.read(image) }
            ?.let { (print, pet) -> onName(print, pet) }
    }

    private fun printOf(frame: Frame) = findCard(frame)?.let { Fingerprint.of(frame, it.picture) } ?: missed!!

    private companion object {
        /** Un vrai nom du jeu, sans les signes étranges d'une lecture ratée. */
        val NAME = Regex("[A-Z][A-Za-z0-9'’&.! -]{3,40}")
    }
}

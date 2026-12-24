package fr.shadeleo.petvalues.desktop

import fr.shadeleo.petvalues.DatabaseStore
import java.nio.channels.FileChannel
import java.nio.channels.OverlappingFileLockException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption

/** Nom montré au joueur. Celui du Microsoft Store ne reprend pas le nom du jeu. */
val APP_NAME: String get() = if (System.getProperty("paquet") != null) "Pet Trade Values" else "Values Adopt Me"

/**
 * Le classeur Excel du joueur. Il est relu tout seul : il ne doit donc jamais être dans Téléchargements, où un site
 * pourrait déposer de fausses values sous le même nom.
 */
fun workbook(folder: Path): Path = folder.resolve("Mes values.xlsx")

/** Dossier des données du joueur, dans son dossier personnel. Celles d'une ancienne version y sont copiées une fois. */
fun dataFolder(home: Path = Path.of(System.getProperty("user.home")), old: Path? = System.getenv("LOCALAPPDATA")?.let { Path.of(it, "ValuesAdoptMe") }): Path {
    val folder = home.resolve("ValuesAdoptMe").resolve("donnees")
    Files.createDirectories(folder)
    if (old != null) for (name in listOf("mes-pets.json", "mes-values.json", "images-vues.bin", "dernier-excel.xlsx")) {
        val from = old.resolve(name); val to = folder.resolve(name)
        if (Files.exists(from) && !Files.exists(to)) Files.copy(from, to)
    }
    return folder
}

/**
 * Version du Microsoft Store : son dossier [bundled] ne peut pas être modifié, donc les values fournies sont copiées dans [folder].
 * Des values plus récentes, prises avec le bouton de mise à jour, ne sont jamais remplacées.
 */
fun copyBundled(bundled: Path, folder: Path) {
    val given = DatabaseStore(bundled.resolve("pet.bd")).load() ?: return
    val present = try { DatabaseStore(folder.resolve("pet.bd")).load() } catch (_: Exception) { null } // abîmées : on les remplace
    if (present != null && present.fetchedAtMillis >= given.fetchedAtMillis) return
    val images = Files.createDirectories(folder.resolve("images-pets"))
    // Les images d'abord, l'index ensuite, les values en dernier : une copie coupée reprend au prochain lancement.
    Files.list(bundled.resolve("images-pets")).use { all ->
        all.sorted(compareBy { it.fileName.toString() == "index.json" }).forEach { replace(it, images.resolve(it.fileName.toString())) }
    }
    replace(bundled.resolve("pet.bd"), folder.resolve("pet.bd"))
}

private fun replace(from: Path, to: Path) {
    val part = to.resolveSibling("${to.fileName}.part")
    Files.copy(from, part, StandardCopyOption.REPLACE_EXISTING)
    Files.move(part, to, StandardCopyOption.REPLACE_EXISTING)
}

/** Une seule app à la fois : un deuxième lancement montre simplement celle qui tourne déjà. */
class OnlyOne(folder: Path) {
    private val call = folder.resolve("montrer")
    private val channel = FileChannel.open(folder.resolve("ouverte"), StandardOpenOption.CREATE, StandardOpenOption.WRITE)
    private val lock = try { channel.tryLock() } catch (_: OverlappingFileLockException) { null }
    val first get() = lock != null

    init { if (first) Files.deleteIfExists(call) }

    fun callFirst() { if (!Files.exists(call)) Files.createFile(call) }
    fun called() = Files.deleteIfExists(call)
    fun close() { lock?.release(); channel.close() }
}

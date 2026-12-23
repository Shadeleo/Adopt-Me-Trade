package fr.shadeleo.petvalues.desktop

import java.nio.channels.FileChannel
import java.nio.channels.OverlappingFileLockException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption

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

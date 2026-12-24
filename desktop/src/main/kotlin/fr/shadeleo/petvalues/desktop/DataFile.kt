package fr.shadeleo.petvalues.desktop

import fr.shadeleo.petvalues.DatabaseStore
import fr.shadeleo.petvalues.catalogIndex
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.zip.ZipInputStream

/** Le fichier de données le plus récent parmi les téléchargements, même renommé « … (1).zip » par le navigateur. */
fun findData(downloads: Path): Path? = try {
    Files.newDirectoryStream(downloads, "Values-Adopt-Me-donnees*.zip").use { all -> all.maxByOrNull { Files.getLastModifiedTime(it) } }
} catch (_: IOException) { null }

/**
 * Installe pet.bd et images-pets/ dans [folder]. Rien ne change si l'archive est incomplète, et ce que le joueur
 * a déjà réglé lui-même (ses pets, ses values) n'est jamais remplacé.
 */
fun installData(archive: Path, folder: Path, limit: Long = 300_000_000) {
    val fresh = Files.createTempDirectory(folder, "neuf")
    try {
        var size = 0L
        var files = 0
        val buffer = ByteArray(64 * 1024)
        ZipInputStream(Files.newInputStream(archive).buffered()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (++files > 10_000) throw IOException("archive trop grande")
                val target = fresh.resolve(entry.name.replace('\\', '/')).normalize()
                if (!target.startsWith(fresh)) throw IOException("archive incorrecte")
                if (entry.isDirectory) { Files.createDirectories(target); continue }
                Files.createDirectories(target.parent)
                Files.newOutputStream(target).use { out ->
                    while (true) {
                        val read = zip.read(buffer)
                        if (read < 0) break
                        size += read
                        if (size > limit) throw IOException("archive trop grande")
                        out.write(buffer, 0, read)
                    }
                }
            }
        }
        if (DatabaseStore(fresh.resolve("pet.bd")).load() == null) throw IOException("pet.bd absent ou abîmé")
        val index = fresh.resolve("images-pets").resolve("index.json")
        if (Files.exists(index)) try { catalogIndex(Files.readString(index)) } catch (error: IllegalArgumentException) { throw IOException("index des images abîmé", error) }
        val images = folder.resolve("images-pets")
        if (Files.exists(fresh.resolve("images-pets"))) {
            images.toFile().deleteRecursively()
            Files.move(fresh.resolve("images-pets"), images)
        }
        for (name in listOf("mes-pets.json", "mes-values.json")) {
            val from = fresh.resolve(name); val to = folder.resolve(name)
            if (Files.exists(from) && !Files.exists(to)) Files.move(from, to)
        }
        // En dernier : sa présence veut dire que tout le reste est là.
        Files.move(fresh.resolve("pet.bd"), folder.resolve("pet.bd"), StandardCopyOption.REPLACE_EXISTING)
    } finally {
        fresh.toFile().deleteRecursively()
    }
}

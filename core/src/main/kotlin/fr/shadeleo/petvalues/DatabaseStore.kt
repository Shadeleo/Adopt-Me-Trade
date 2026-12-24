package fr.shadeleo.petvalues

import kotlinx.serialization.json.Json
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.time.Duration
import java.time.Instant

/** Renvoie null si le contenu est illisible. */
fun parseDatabase(bytes: ByteArray): PetDatabase? = runCatching { Json.decodeFromString<PetDatabase>(bytes.decodeToString()) }.getOrNull()

class DatabaseStore(private val file: Path) {
    /** Renvoie null si le fichier est absent ou illisible. */
    fun load(): PetDatabase? = try { parseDatabase(Files.readAllBytes(file)) } catch (_: java.io.IOException) { null }

    fun save(database: PetDatabase) {
        val target = file.toAbsolutePath()
        Files.createDirectories(target.parent)
        val temporary = Files.createTempFile(target.parent, "values", ".tmp")
        try {
            Files.write(temporary, Json.encodeToString(PetDatabase.serializer(), database).encodeToByteArray())
            Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(temporary)
        }
    }
}

fun PetDatabase.isStale(now: Instant): Boolean =
    Duration.between(Instant.ofEpochMilli(fetchedAtMillis), now) > Duration.ofHours(48)

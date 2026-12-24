package fr.shadeleo.petvalues

import kotlinx.serialization.json.Json
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

/** Accès autorisé aux values. L'implémentation dépend de l'accord du fournisseur. */
fun interface ValueSource {
    fun fetch(): PetDatabase
}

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

sealed interface UpdateResult {
    data object NotDue : UpdateResult
    data class Updated(val database: PetDatabase) : UpdateResult
    data class Rejected(val problems: List<String>) : UpdateResult
    data class Failed(val error: Exception) : UpdateResult
}

class DailyUpdater(private val source: ValueSource, private val store: DatabaseStore) {
    private var lastFailure: Instant? = null

    @Synchronized
    fun update(now: Instant): UpdateResult {
        val previous = store.load()
        if (previous != null && utcDay(Instant.ofEpochMilli(previous.fetchedAtMillis)) == utcDay(now)) {
            return UpdateResult.NotDue
        }
        lastFailure?.let { if (now < it.plus(RETRY_DELAY)) return UpdateResult.NotDue }
        return try {
            val fresh = source.fetch().copy(fetchedAtMillis = now.toEpochMilli())
            val problems = validateUpdate(fresh, previous)
            if (problems.isEmpty()) {
                store.save(fresh)
                lastFailure = null
                UpdateResult.Updated(fresh)
            } else {
                lastFailure = now
                UpdateResult.Rejected(problems)
            }
        } catch (error: Exception) {
            lastFailure = now
            UpdateResult.Failed(error)
        }
    }

    private fun utcDay(instant: Instant) = instant.atZone(ZoneOffset.UTC).toLocalDate()

    private companion object {
        val RETRY_DELAY: Duration = Duration.ofHours(1)
    }
}

fun PetDatabase.isStale(now: Instant): Boolean =
    Duration.between(Instant.ofEpochMilli(fetchedAtMillis), now) > Duration.ofHours(48)

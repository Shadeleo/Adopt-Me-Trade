package fr.shadeleo.petvalues

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors

sealed interface Refreshed {
    /** [pictures] : nombre d'images ajoutées. */
    data class Updated(val database: PetDatabase, val pictures: Int) : Refreshed
    data object UpToDate : Refreshed
    /** Le fichier en ligne est abîmé ou suspect : rien n'a changé. */
    data class Refused(val reason: String) : Refreshed
    /** Pas d'internet, ou GitHub ne répond pas : rien n'a changé. */
    data class Offline(val error: IOException) : Refreshed
}

/** Le message court du pop-up. [date] : jour des values maintenant affichées. */
fun Refreshed.said(date: String) = when (this) {
    is Refreshed.Updated -> "✓ $date"
    Refreshed.UpToDate -> "Déjà à jour"
    is Refreshed.Refused -> "Values gardées"
    is Refreshed.Offline -> "Connexion ratée"
}

/**
 * Les dernières values, déposées sur le GitHub du projet. [read] lit un fichier en ligne, limité à un nombre d'octets.
 * Rien n'est envoyé, et ce que le joueur a changé lui-même est rangé ailleurs : ce n'est jamais touché.
 */
class OnlineValues(private val key: String = KEY, private val read: (name: String, limit: Int) -> ByteArray = ::download) {
    /**
     * Met à jour [folder] (pet.bd et images-pets/) si les values en ligne sont plus récentes que [current].
     * [has] : images déjà fournies avec l'app. À appeler hors du fil d'affichage.
     */
    fun update(folder: Path, current: PetDatabase?, has: (String) -> Boolean = { false }): Refreshed {
        try {
            // Avant tout, la preuve que ces fichiers viennent bien de nous : même un GitHub piraté ne peut pas la fabriquer.
            val list = read("empreintes.txt", 4_000_000)
            if (!signed(list, read("empreintes.sig", 200), key)) return Refreshed.Refused("signature fausse")
            val prints = list.decodeToString().lineSequence().filter { it.length > 65 }.associate { it.substring(65) to it.substring(0, 64) }
            fun genuine(name: String, bytes: ByteArray) = prints[name] == sha256(bytes)
            val bytes = read("pet.bd", 20_000_000)
            if (!genuine("pet.bd", bytes)) return Refreshed.Refused("pet.bd ne correspond pas à la signature")
            val fresh = parseDatabase(bytes) ?: return Refreshed.Refused("pet.bd illisible")
            if (current != null && fresh.fetchedAtMillis <= current.fetchedAtMillis) return Refreshed.UpToDate
            val problems = validateUpdate(fresh, current)
            if (problems.isNotEmpty()) return Refreshed.Refused(problems.joinToString())
            val index = read("images-pets/index.json", 5_000_000)
            if (!genuine("images-pets/index.json", index)) return Refreshed.Refused("index des images ne correspond pas à la signature")
            val names = try { catalogIndex(index.decodeToString()).values.toSet() } catch (error: Exception) { return Refreshed.Refused("index des images : ${error.message}") }
            if (names.size > 20_000) return Refreshed.Refused("trop d'images")
            val images = folder.resolve("images-pets")
            Files.createDirectories(images)
            val missing = names.filter { !has(it) && !Files.exists(images.resolve(it)) }
            // Par petits groupes : une par une, des centaines d'images prendraient une minute. Une image déjà arrivée n'est jamais reprise.
            val workers = Executors.newFixedThreadPool(8)
            try {
                val waiting = missing.map { name ->
                    workers.submit(Callable { read("images-pets/$name", 64_000).let { bytes -> (genuine("images-pets/$name", bytes) && isPicture(bytes)).also { if (it) put(images.resolve(name), bytes) } } })
                }
                for ((i, one) in waiting.withIndex()) {
                    val good = try { one.get() } catch (error: ExecutionException) { throw error.cause as? IOException ?: IOException(error.cause) }
                    if (!good) return Refreshed.Refused("image ${missing[i]} incorrecte")
                }
            } finally {
                workers.shutdownNow()
            }
            // Les images d'abord, pet.bd en dernier : une coupure au milieu laisse les anciennes values en place.
            put(images.resolve("index.json"), index)
            put(folder.resolve("pet.bd"), bytes)
            return Refreshed.Updated(fresh, missing.size)
        } catch (error: IOException) {
            return Refreshed.Offline(error)
        }
    }

    private fun put(target: Path, bytes: ByteArray) {
        val temporary = Files.createTempFile(target.parent, "neuf", ".tmp")
        try {
            Files.write(temporary, bytes)
            Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(temporary)
        }
    }

    /** Une image PNG entière, à la taille attendue par la reconnaissance. */
    private fun isPicture(bytes: ByteArray): Boolean {
        fun number(at: Int) = (0..3).fold(0) { sum, i -> (sum shl 8) or (bytes[at + i].toInt() and 255) }
        return bytes.size > 45 && number(0) == 0x89504E47.toInt() && number(16) == Catalog.SIDE && number(20) == Catalog.SIDE &&
            bytes.decodeToString(bytes.size - 8, bytes.size - 4) == "IEND"
    }

    companion object {
        /** Notre clé publique. La clé secrète qui signe les values ne quitte jamais le PC du projet. */
        const val KEY = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEE62HSVnGoSow6daPHxqhBLua9ecuVlYLz5jNu20NlLF0JZMOxl1maafYh/Ezcwt+i56tWl+J2hxrISL3Rz+oLw=="

        private fun sha256(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

        private fun signed(content: ByteArray, signature: ByteArray, key: String) = try {
            Signature.getInstance("SHA256withECDSA").run {
                initVerify(KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(key))))
                update(content)
                verify(signature)
            }
        } catch (_: GeneralSecurityException) { false }

        /** Branche du projet qui ne contient que les values et les images. */
        const val ADDRESS = "https://raw.githubusercontent.com/Shadeleo/Adopt-Me-Trade/donnees/"

        private fun download(name: String, limit: Int): ByteArray {
            val link = URL(ADDRESS + name.split('/').joinToString("/") { java.net.URLEncoder.encode(it, "UTF-8").replace("+", "%20") }).openConnection() as HttpURLConnection
            link.connectTimeout = 10_000; link.readTimeout = 15_000
            link.useCaches = false
            link.instanceFollowRedirects = false // jamais ailleurs que sur notre GitHub
            // La connexion reste ouverte pour le fichier suivant : c'est bien plus rapide.
            if (link.responseCode != 200) throw IOException("$name : réponse ${link.responseCode}")
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(64 * 1024)
            link.inputStream.use { input ->
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    out.write(buffer, 0, count)
                    if (out.size() > limit) throw IOException("$name : trop grand")
                }
            }
            return out.toByteArray()
        }
    }
}

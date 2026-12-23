package fr.shadeleo.petvalues.android

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import fr.shadeleo.petvalues.*
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipInputStream

/** Les values et images de l'appareil : une archive choisie par le joueur, sinon celles glissées dans une version personnelle. */
class Values private constructor(val database: PetDatabase, private val catalog: Catalog?) {
    fun appraiser(system: ValueSystem = ValueSystem.SHARK) = Appraiser(database, PetLibrary(emptyList()), system, catalog)

    companion object {
        private fun folder(context: Context) = File(context.filesDir, "base")

        fun present(context: Context) = File(folder(context), "pet.bd").exists() || context.assets.list("base").orEmpty().contains("pet.bd")

        /** Null s'il n'y a pas encore de values. Prend quelques secondes : jamais sur le fil d'affichage. */
        fun load(context: Context): Values? {
            if (!present(context)) return null
            val own = File(folder(context), "pet.bd").exists()
            fun open(name: String): InputStream = if (own) File(folder(context), name).inputStream() else context.assets.open("base/$name")
            val file = File(context.cacheDir, "pet.bd")
            open("pet.bd").use { from -> file.outputStream().use(from::copyTo) }
            val database = DatabaseStore(file.toPath()).load()?.withFrost() ?: return null
            val catalog = try {
                val names = open("images-pets/index.json").use { catalogIndex(it.readBytes().decodeToString()) }
                Catalog(names.entries.toList().parallelStream().map { (id, name) ->
                    val image = open("images-pets/$name").use(BitmapFactory::decodeStream) ?: throw IOException("image $name illisible")
                    val pixels = IntArray(Catalog.SIDE * Catalog.SIDE)
                    image.getPixels(pixels, 0, Catalog.SIDE, 0, 0, Catalog.SIDE, Catalog.SIDE)
                    image.recycle()
                    CatalogImage(id, pixels, id.substringBefore('/', PETS))
                }.collect(java.util.stream.Collectors.toList()))
            } catch (error: IOException) {
                android.util.Log.w("Values", "Images illisibles", error)
                null
            }
            return Values(database, catalog)
        }

        /** Installe une archive .zip contenant pet.bd et images-pets/. L'ancienne base ne part que si la nouvelle est complète. */
        fun import(context: Context, from: Uri) {
            val fresh = File(context.filesDir, "base-neuve").apply { deleteRecursively(); mkdirs() }
            val root = fresh.canonicalPath + File.separator
            var size = 0L
            ZipInputStream((context.contentResolver.openInputStream(from) ?: throw IOException("fichier illisible")).buffered()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val target = File(fresh, entry.name.replace('\\', '/'))
                    if (!target.canonicalPath.startsWith(root)) throw IOException("archive incorrecte")
                    if (entry.isDirectory) { target.mkdirs(); continue }
                    target.parentFile!!.mkdirs()
                    target.outputStream().use { out ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val read = zip.read(buffer)
                            if (read < 0) break
                            size += read
                            if (size > 300_000_000) throw IOException("archive trop grande")
                            out.write(buffer, 0, read)
                        }
                    }
                }
            }
            if (DatabaseStore(File(fresh, "pet.bd").toPath()).load() == null) { fresh.deleteRecursively(); throw IOException("pet.bd absent de l'archive") }
            folder(context).deleteRecursively()
            if (!fresh.renameTo(folder(context))) throw IOException("copie impossible")
        }
    }
}

package fr.shadeleo.petvalues.android

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import fr.shadeleo.petvalues.*
import java.io.File
import java.io.IOException

/** Les values et images fournies avec l'app, et ce que le joueur a changé. */
class Values private constructor(private val context: Context, val site: PetDatabase, private val names: Map<String, String>, private val catalog: Catalog?) {
    val pets = MyPets(File(context.filesDir, PETS_FILE).toPath())
    val own = MyValues(File(context.filesDir, "mes-values.json").toPath())
    val database get() = site.withMine(own.values).withFrost()

    fun appraiser(system: ValueSystem): Appraiser = database.let { Appraiser(it, pets.library(it), system, catalog) }
    fun picture(id: String?): Bitmap? = names[id]?.let { context.assets.open("base/images-pets/$it").use(BitmapFactory::decodeStream) }

    companion object {
        private const val PETS_FILE = "mes-pets.json"

        /** Prend quelques secondes : jamais sur le fil d'affichage. */
        fun load(context: Context): Values? {
            fun open(name: String) = context.assets.open("base/$name")
            fun copy(name: String, to: File) = to.apply { open(name).use { from -> outputStream().use(from::copyTo) } }
            // Les pets déjà reconnus, fournis avec l'app : seulement au premier lancement.
            File(context.filesDir, PETS_FILE).let { if (!it.exists()) copy(PETS_FILE, it) }
            val site = DatabaseStore(copy("pet.bd", File(context.cacheDir, "pet.bd")).toPath()).load() ?: return null
            val names = open("images-pets/index.json").use { catalogIndex(it.readBytes().decodeToString()) }
            val catalog = try {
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
            return Values(context.applicationContext, site, names, catalog)
        }
    }
}

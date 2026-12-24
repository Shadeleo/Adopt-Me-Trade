package fr.shadeleo.petvalues.android

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import fr.shadeleo.petvalues.*
import java.io.File
import java.io.IOException
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask

/** Les values et images fournies avec l'app ou téléchargées depuis, et ce que le joueur a changé. */
class Values private constructor(private val context: Context, val site: PetDatabase, private val names: Map<String, String>, private val catalog: Catalog?) {
    val pets = MyPets(File(context.filesDir, PETS_FILE).toPath())
    val own = MyValues(File(context.filesDir, "mes-values.json").toPath())
    val database get() = site.withMine(own.values).withFrost()

    fun appraiser(system: ValueSystem): Appraiser = database.let { Appraiser(it, pets.library(it), system, catalog) }
    fun picture(id: String?): Bitmap? = names[id]?.let { picture(context, it).use(BitmapFactory::decodeStream) }

    companion object {
        private const val PETS_FILE = "mes-pets.json"
        /** Ce que le bouton de mise à jour a téléchargé. */
        private fun updates(context: Context) = File(context.filesDir, "maj")
        private fun picture(context: Context, name: String) =
            File(updates(context), "images-pets/$name").let { if (it.exists()) it.inputStream() else context.assets.open("base/images-pets/$name") }

        /** Télécharge les dernières values. Jamais sur le fil d'affichage. */
        fun update(context: Context, current: PetDatabase?): Refreshed {
            val given = context.assets.list("base/images-pets").orEmpty().toSet()
            return OnlineValues().update(updates(context).apply { mkdirs() }.toPath(), current) { it in given }
        }

        private var prepared: FutureTask<Values?>? = null

        /** Charge tout d'avance, dès l'accueil : les values sont prêtes quand le jeu s'ouvre. */
        @Synchronized fun prepare(context: Context) {
            if (prepared == null) prepared = FutureTask { load(context.applicationContext) }.also { Thread(it).start() }
        }

        /** Ce que [prepare] a chargé, une seule fois ; sinon, un chargement normal. */
        fun ready(context: Context): Values? {
            val waiting = synchronized(this) { prepared.also { prepared = null } } ?: return load(context)
            return try { waiting.get() } catch (error: ExecutionException) { throw error.cause as? IOException ?: IOException(error.cause) }
        }

        /** Prend quelques secondes : jamais sur le fil d'affichage. */
        fun load(context: Context): Values? {
            fun open(name: String) = context.assets.open("base/$name")
            fun copy(name: String, to: File) = to.apply { open(name).use { from -> outputStream().use(from::copyTo) } }
            // Les pets déjà reconnus, fournis avec l'app : seulement au premier lancement.
            File(context.filesDir, PETS_FILE).let { if (!it.exists()) copy(PETS_FILE, it) }
            // Les values téléchargées, sauf si une nouvelle version de l'app en apporte de plus récentes.
            val given = parseDatabase(open("pet.bd").use { it.readBytes() })
            val fetched = DatabaseStore(File(updates(context), "pet.bd").toPath()).load()?.takeIf { given == null || it.fetchedAtMillis > given.fetchedAtMillis }
            val site = fetched ?: given ?: return null
            val names = (if (fetched != null) File(updates(context), "images-pets/index.json").inputStream() else open("images-pets/index.json")).use { catalogIndex(it.readBytes().decodeToString()) }
            val catalog = try {
                Catalog(names.entries.toList().parallelStream().map { (id, name) ->
                    val image = picture(context, name).use(BitmapFactory::decodeStream) ?: throw IOException("image $name illisible")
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

package fr.shadeleo.petvalues.android

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import fr.shadeleo.petvalues.*
import java.io.File
import java.io.IOException

/** La base dans un classeur Excel du dossier Téléchargements, dans les deux sens, comme sur PC. */
class ExcelFile(private val context: Context) {
    private val prefs = context.getSharedPreferences("excel", Context.MODE_PRIVATE)
    /** Copie du dernier classeur échangé, pour savoir quelles cases le joueur a changées. */
    private val given = File(context.filesDir, "dernier-excel.xlsx")

    /** Écrit la base et renvoie son adresse. */
    fun write(database: PetDatabase): Uri {
        val bytes = database.toExcel()
        val files = context.contentResolver
        fun save(to: Uri) = (files.openOutputStream(to, "wt") ?: throw IOException("écriture impossible")).use { it.write(bytes) }
        val place = prefs.getString("adresse", null)?.let(Uri::parse)?.takeIf { old -> try { save(old); true } catch (_: IOException) { false } catch (_: SecurityException) { false } }
            ?: (files.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, "Values Adopt Me.xlsx"); put(MediaStore.Downloads.MIME_TYPE, TYPE)
            }) ?: throw IOException("création impossible")).also(::save)
        prefs.edit().putString("adresse", place.toString()).apply()
        given.writeBytes(bytes)
        return place
    }

    /** Les values du joueur après ses changements, ou null s'il n'y a rien de nouveau. */
    fun edits(site: PetDatabase, mine: List<MyValue>): List<MyValue>? {
        val place = prefs.getString("adresse", null)?.let(Uri::parse) ?: return null
        if (!given.exists()) return null
        val bytes = try { context.contentResolver.openInputStream(place)?.use { it.readAtMost(10_000_000) } } catch (_: IOException) { null } catch (_: SecurityException) { null } ?: return null
        val before = given.readBytes()
        if (bytes.contentEquals(before)) return null
        val next = site.withEdits(mine, readExcel(before), readExcel(bytes))
        given.writeBytes(bytes)
        return next.takeIf { it.toSet() != mine.toSet() }
    }

    private fun java.io.InputStream.readAtMost(limit: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val count = read(buffer)
            if (count < 0) return out.toByteArray()
            if (out.size() + count > limit) throw IOException("classeur trop gros")
            out.write(buffer, 0, count)
        }
    }

    fun open(place: Uri) = context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(place, TYPE)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION))

    private companion object { const val TYPE = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" }
}

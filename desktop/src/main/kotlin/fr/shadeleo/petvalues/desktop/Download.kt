package fr.shadeleo.petvalues.desktop

import fr.shadeleo.petvalues.MyValue
import fr.shadeleo.petvalues.PetDatabase
import fr.shadeleo.petvalues.readExcel
import fr.shadeleo.petvalues.toExcel
import fr.shadeleo.petvalues.withEdits
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.FileTime

/**
 * La base dans Excel, dans les deux sens. [file] : le classeur que le joueur modifie. [given] : copie du dernier
 * classeur échangé, pour savoir quelles cases il a changées.
 */
class ExcelBase(val file: Path, private val given: Path) {
    private var seen: FileTime? = null

    /** Écrit la base actuelle. Faux si le classeur est ouvert dans Excel, qui le protège : il reste tel quel. */
    fun write(database: PetDatabase): Boolean {
        val bytes = database.toExcel()
        Files.createDirectories(file.parent)
        try { Files.write(file, bytes) } catch (_: IOException) { return false }
        keep(bytes)
        return true
    }

    /**
     * Les values du joueur après ses changements, ou null s'il n'y a rien de nouveau. [site] : la base sans ses changements.
     * Lève une exception si le classeur n'est pas lisible.
     */
    fun edits(site: PetDatabase, mine: List<MyValue>): List<MyValue>? {
        if (!Files.exists(file) || !Files.exists(given)) return null
        val time = Files.getLastModifiedTime(file)
        if (time == seen) return null
        val bytes = try { Files.readAllBytes(file) } catch (_: IOException) { return null } // Excel est en train de l'écrire
        seen = time
        val before = Files.readAllBytes(given)
        if (bytes.contentEquals(before)) return null
        val next = site.withEdits(mine, readExcel(before), readExcel(bytes))
        keep(bytes)
        return next.takeIf { it.toSet() != mine.toSet() }
    }

    private fun keep(bytes: ByteArray) {
        Files.createDirectories(given.parent)
        val temporary = given.resolveSibling("${given.fileName}.tmp")
        Files.write(temporary, bytes)
        Files.move(temporary, given, StandardCopyOption.REPLACE_EXISTING)
        seen = Files.getLastModifiedTime(file)
    }
}

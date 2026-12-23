package fr.shadeleo.petvalues.desktop

import fr.shadeleo.petvalues.Badges
import fr.shadeleo.petvalues.Growth
import fr.shadeleo.petvalues.Seen
import java.io.DataInputStream
import java.io.DataOutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

/** Les petites images des cases déjà reconnues, gardées sur le PC : à la prochaine ouverture, leurs values s'affichent tout de suite. */
class SeenMemory(private val file: Path) {
    private var all: Map<Set<String>?, List<Seen>> = load()

    @Synchronized
    fun of(types: Set<String>?): List<Seen> = all[types].orEmpty()

    @Synchronized
    fun save(seen: Map<Set<String>?, List<Seen>>) {
        all = all + seen
        try {
            Files.createDirectories(file.toAbsolutePath().parent)
            val temporary = file.resolveSibling("${file.fileName}.tmp")
            DataOutputStream(Files.newOutputStream(temporary).buffered()).use { out ->
                out.writeInt(VERSION)
                out.writeInt(all.values.sumOf { it.size })
                for ((types, list) in all) for (one in list) {
                    out.writeUTF(types?.sorted()?.joinToString("|").orEmpty())
                    out.writeUTF(one.id)
                    val badges = one.badges
                    out.writeByte(if (badges == null) -1 else badges.growth.ordinal * 4 + (if (badges.fly) 2 else 0) + (if (badges.ride) 1 else 0))
                    one.pixels.forEach { out.writeByte(it shr 16); out.writeByte(it shr 8); out.writeByte(it) }
                }
            }
            Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING)
        } catch (error: java.io.IOException) {
            System.err.println("Images vues non enregistrées : $error")
        }
    }

    /** Ce fichier n'est qu'une aide : absent ou abîmé, tout est simplement réappris. */
    private fun load(): Map<Set<String>?, List<Seen>> = try {
        if (!Files.exists(file)) emptyMap() else DataInputStream(Files.newInputStream(file).buffered()).use { input ->
            if (input.readInt() != VERSION) return@use emptyMap()
            List(input.readInt().also { require(it in 0..100_000) }) {
                val types = input.readUTF().ifEmpty { null }?.split('|')?.toSet()
                val id = input.readUTF()
                val code = input.readByte().toInt()
                val bytes = input.readNBytes(SIZE * SIZE * 3)
                fun at(i: Int) = bytes[i].toInt() and 255
                types to Seen(IntArray(SIZE * SIZE) { i -> (at(i * 3) shl 16) or (at(i * 3 + 1) shl 8) or at(i * 3 + 2) }, id,
                    if (code < 0) null else Badges(Growth.entries[code / 4], code and 2 != 0, code and 1 != 0))
            }.groupBy({ it.first }, { it.second })
        }
    } catch (error: Exception) {
        System.err.println("Images vues illisibles : $error")
        emptyMap()
    }

    private companion object { /** 1 : quelques objets y étaient confondus. */ const val VERSION = 2; const val SIZE = 24 }
}

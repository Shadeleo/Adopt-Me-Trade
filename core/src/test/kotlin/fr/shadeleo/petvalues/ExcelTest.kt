package fr.shadeleo.petvalues

import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.*

class ExcelTest {
    @Test fun classeurLisible() {
        val pet = PetEntry("a", "Tom & <Jerry>", values = listOf(
            VariantValue(system = ValueSystem.SHARK, value = 0.14), VariantValue(Growth.MEGA, true, true, ValueSystem.SHARK, 6480.0)))
        val item = PetEntry("toys/b", "Ukulele", values = listOf(VariantValue(system = ValueSystem.SHARK, value = 3.4)), type = "toys")
        val bytes = PetDatabase("", 0, listOf(pet, item)).withFrost().toExcel()
        val parts = mutableMapOf<String, org.w3c.dom.Document>()
        ZipInputStream(bytes.inputStream()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                parts[entry.name] = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(zip.readBytes().inputStream())
            }
        }
        val rows = parts.getValue("xl/worksheets/sheet1.xml").getElementsByTagName("row")
        fun cells(row: Int) = rows.item(row).childNodes.let { list -> (0 until list.length).map { list.item(it).textContent } }
        assertEquals(listOf("Pet", "Normal", "Normal Ride", "Normal Fly", "Normal Fly Ride", "Neon"), cells(0).take(6))
        assertEquals("Tom & <Jerry>", cells(1).first())
        assertEquals("0.14", cells(1)[1]); assertEquals("6480.0", cells(1).last()); assertEquals(13, cells(1).size)
        val frost = parts.getValue("xl/worksheets/sheet2.xml").getElementsByTagName("row").item(1).lastChild.lastChild.textContent.toDouble()
        assertEquals(6480 / 340.0, frost, 1e-9)
        val items = parts.getValue("xl/worksheets/sheet3.xml").getElementsByTagName("row").item(1).childNodes
        assertEquals(listOf("Ukulele", "Jouets", "3.4", "0.01"), (0 until items.length).map { items.item(it).lastChild.textContent })
        assertEquals(2, rows.length)
        // Relu tel quel, y compris après un passage par la mise en forme d'Excel.
        val read = readExcel(bytes)
        assertEquals(mapOf(Badges() to 0.14, Badges(Growth.MEGA, true, true) to 6480.0), read[Item("Tom & <Jerry>", PETS)])
        assertEquals(mapOf(Badges() to 3.4), read[Item("Ukulele", "toys")])
        val real = Path.of("../pet.bd")
        if (Files.exists(real)) Files.write(Path.of("build/values.xlsx"), DatabaseStore(real).load()!!.withFrost().toExcel())
    }

    @Test fun changementsRepris() {
        fun pet(name: String, value: Double) = PetEntry(name, name, values = listOf(VariantValue(system = ValueSystem.SHARK, value = value), VariantValue(Growth.NEON, system = ValueSystem.SHARK, value = value * 3)))
        val site = PetDatabase("", 0, listOf(pet("Dog", 1.0), pet("Cat", 2.0), PetEntry("toys/Ball", "Ball", values = listOf(VariantValue(system = ValueSystem.SHARK, value = 0.5)), type = "toys")))
        val neon = Badges(Growth.NEON)
        val mine = listOf(MyValue("Cat", Badges(), 9.0), MyValue("perso/Santa Beard", Badges(), null, "pet wear"), MyValue("perso/Vieux", Badges(), 1.0, "toys"))
        val before = readExcel(site.withMine(mine).toExcel())
        assertEquals(mine, site.withEdits(mine, before, before), "rien de changé")
        val after = before + mapOf(
            Item("Dog", PETS) to mapOf(Badges() to 1.0, neon to 7.0), // value changée
            Item("Cat", PETS) to mapOf(neon to 6.0), // case vidée : retour au site
            Item("Santa Beard", "pet wear") to mapOf(Badges() to 0.2), // value complétée
            Item("Mon Lit", "toys") to mapOf(Badges() to 4.0), // ligne ajoutée
        ) - Item("Vieux", "toys")
        val next = site.withEdits(mine, before, after)
        assertEquals(setOf(MyValue("Dog", neon, 7.0), MyValue("perso/Santa Beard", Badges(), 0.2, "pet wear"), MyValue("perso/Mon Lit", Badges(), 4.0, "toys")), next.toSet())
        val result = site.withMine(next)
        assertEquals(4.0, result.pets.first { it.name == "Mon Lit" }.valueOf(ValueSystem.SHARK, Growth.NORMAL, false, false))
        assertEquals(2.0, result.pets.first { it.name == "Cat" }.valueOf(ValueSystem.SHARK, Growth.NORMAL, false, false))
        // Une value corrigée dans l'app après l'export n'est pas écrasée par le vieux classeur.
        val later = mine + MyValue("Dog", Badges(), 5.0)
        assertTrue(MyValue("Dog", Badges(), 5.0) in site.withEdits(later, before, after))
    }

    private fun zip(vararg files: Pair<String, ByteArray>) = java.io.ByteArrayOutputStream().also { out ->
        java.util.zip.ZipOutputStream(out).use { zip -> files.forEach { (name, bytes) -> zip.putNextEntry(java.util.zip.ZipEntry(name)); zip.write(bytes) } }
    }.toByteArray()

    /** Un classeur de quelques kilo-octets qui se déplie en 80 Mo, ou qui veut faire lire un autre fichier. */
    @Test fun classeursPiegesRefuses() {
        assertFailsWith<IllegalArgumentException> { readExcel(zip("xl/workbook.xml" to ByteArray(80_000_000))) }
        val trap = """<?xml version="1.0"?><!DOCTYPE a [<!ENTITY x SYSTEM "file:///etc/passwd">]><a>&x;</a>"""
        for (code in listOf(Charsets.UTF_8, Charsets.UTF_16, Charsets.UTF_16LE)) assertFailsWith<IllegalArgumentException> { readExcel(zip("xl/workbook.xml" to trap.toByteArray(code))) }
        assertFailsWith<IllegalArgumentException> { readExcel(zip(*(0..300).map { "xl/$it.xml" to ByteArray(1) }.toTypedArray())) }
    }
}

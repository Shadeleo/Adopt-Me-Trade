package fr.shadeleo.petvalues

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

private val VERSIONS = Growth.entries.flatMap { growth -> listOf(false to false, false to true, true to false, true to true).map { Badges(growth, it.first, it.second) } }
private fun title(badges: Badges) = listOfNotNull(
    when (badges.growth) { Growth.NORMAL -> "Normal"; Growth.NEON -> "Neon"; Growth.MEGA -> "Mega" },
    "Fly".takeIf { badges.fly }, "Ride".takeIf { badges.ride },
).joinToString(" ")

private const val PET_SHEET = "Pets"
private const val OBJECT_SHEET = "Objets"
private val HELP = listOf(
    "Ta base de données Adopt Me",
    "1. Change les values que tu veux dans les feuilles « Pets » et « Objets » (en Shark).",
    "2. Enregistre (Ctrl + S) : l'app reprend tes changements toute seule en quelques secondes.",
    "Pour ajouter un pet ou un objet : écris son nom et sa value sur une nouvelle ligne, tout en bas.",
    "Pour revenir à la value d'Elvebredd : vide la case.",
    "Une case vide dans « Objets » : l'app a vu cet objet dans ton sac, mais il n'a pas de value sur le site.",
    "La feuille « Frost » se calcule toute seule (Shark ÷ 340), inutile de la modifier.",
)

/** La base entière dans un classeur modifiable : pets et objets en Shark, puis la même chose en Frost, calculée par Excel. */
fun PetDatabase.toExcel(): ByteArray {
    val titles = listOf("Pet") + VERSIONS.map(::title)
    fun text(value: String, style: Int) = """<c t="inlineStr" s="$style"><is><t xml:space="preserve">${escape(value)}</t></is></c>"""
    val (animals, objects) = pets.partition { it.isPet }
    fun head(names: List<String>) = StringBuilder("<row>").apply { names.forEach { append(text(it, 1)) }; append("</row>") }
    fun plain(value: Double) = value.toBigDecimal().toPlainString()
    fun number(value: Double?) = value?.let { "<c><v>${plain(it)}</v></c>" } ?: "<c/>"
    fun frost(cell: String, value: Double?) = """<c${if (value == null) " t=\"str\"" else ""}><f>IF($cell="","",$cell/${SHARK_PER_FROST.toInt()})</f><v>${value?.let { plain(it / SHARK_PER_FROST) }.orEmpty()}</v></c>"""
    fun PetEntry.shark(badges: Badges) = valueOf(ValueSystem.SHARK, badges.growth, badges.fly, badges.ride)
    val sharkRows = head(titles).apply {
        for (pet in animals) {
            append("<row>").append(text(pet.name, 0))
            VERSIONS.forEach { append(number(pet.shark(it))) }
            append("</row>")
        }
    }.toString()
    val frostRows = head(titles).apply {
        animals.forEachIndexed { i, pet ->
            append("""<row><c t="str"><f>$PET_SHEET!A${i + 2}</f><v>${escape(pet.name)}</v></c>""")
            VERSIONS.forEachIndexed { j, badges -> append(frost("$PET_SHEET!${'B' + j}${i + 2}", pet.shark(badges))) }
            append("</row>")
        }
    }.toString()
    val objectTitles = listOf("Objet", "Catégorie", "Shark", "Frost")
    val objectRows = head(objectTitles).apply {
        objects.forEachIndexed { i, item ->
            append("<row>").append(text(item.name, 0)).append(text(CATEGORIES[item.type] ?: item.type, 0))
            append(number(item.shark(Badges()))).append(frost("C${i + 2}", item.shark(Badges()))).append("</row>")
        }
    }.toString()
    val help = HELP.mapIndexed { i, line -> "<row>${text(line, if (i == 0) 1 else 0)}</row>" }.joinToString("")
    val main = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
    val office = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
    val packages = "http://schemas.openxmlformats.org/package/2006"
    fun sheet(rows: String, columns: Int = titles.size, count: Int = animals.size) = """<worksheet xmlns="$main"><sheetViews><sheetView workbookViewId="0"><pane xSplit="1" ySplit="1" topLeftCell="B2" activePane="bottomRight" state="frozen"/></sheetView></sheetViews><cols><col min="1" max="1" width="34" customWidth="1"/><col min="2" max="$columns" width="16" customWidth="1"/></cols><sheetData>$rows</sheetData><autoFilter ref="A1:${'A' + columns - 1}${count + 1}"/></worksheet>"""
    val files = mapOf(
        "[Content_Types].xml" to """<Types xmlns="$packages/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/><Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/><Override PartName="/xl/worksheets/sheet2.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/><Override PartName="/xl/worksheets/sheet3.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/><Override PartName="/xl/worksheets/sheet4.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/><Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/></Types>""",
        "_rels/.rels" to """<Relationships xmlns="$packages/relationships"><Relationship Id="rId1" Type="$office/officeDocument" Target="xl/workbook.xml"/></Relationships>""",
        "xl/workbook.xml" to """<workbook xmlns="$main" xmlns:r="$office"><sheets><sheet name="$PET_SHEET" sheetId="1" r:id="rId1"/><sheet name="$OBJECT_SHEET" sheetId="3" r:id="rId4"/><sheet name="Frost" sheetId="2" r:id="rId3"/><sheet name="Aide" sheetId="4" r:id="rId5"/></sheets></workbook>""",
        "xl/_rels/workbook.xml.rels" to """<Relationships xmlns="$packages/relationships"><Relationship Id="rId1" Type="$office/worksheet" Target="worksheets/sheet1.xml"/><Relationship Id="rId2" Type="$office/styles" Target="styles.xml"/><Relationship Id="rId3" Type="$office/worksheet" Target="worksheets/sheet2.xml"/><Relationship Id="rId4" Type="$office/worksheet" Target="worksheets/sheet3.xml"/><Relationship Id="rId5" Type="$office/worksheet" Target="worksheets/sheet4.xml"/></Relationships>""",
        "xl/styles.xml" to """<styleSheet xmlns="$main"><fonts count="2"><font><sz val="11"/><name val="Calibri"/></font><font><b/><sz val="11"/><color rgb="FFFFFFFF"/><name val="Calibri"/></font></fonts><fills count="3"><fill><patternFill patternType="none"/></fill><fill><patternFill patternType="gray125"/></fill><fill><patternFill patternType="solid"><fgColor rgb="FF137A48"/></patternFill></fill></fills><borders count="1"><border/></borders><cellStyleXfs count="1"><xf/></cellStyleXfs><cellXfs count="2"><xf xfId="0"/><xf xfId="0" fontId="1" fillId="2" applyFont="1" applyFill="1"/></cellXfs></styleSheet>""",
        "xl/worksheets/sheet1.xml" to sheet(sharkRows),
        "xl/worksheets/sheet2.xml" to sheet(frostRows),
        "xl/worksheets/sheet3.xml" to sheet(objectRows, objectTitles.size, objects.size),
        "xl/worksheets/sheet4.xml" to """<worksheet xmlns="$main"><cols><col min="1" max="1" width="110" customWidth="1"/></cols><sheetData>$help</sheetData></worksheet>""",
    )
    val bytes = ByteArrayOutputStream()
    ZipOutputStream(bytes).use { zip ->
        for ((name, content) in files) {
            zip.putNextEntry(ZipEntry(name))
            zip.write("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>$content""".encodeToByteArray())
            zip.closeEntry()
        }
    }
    return bytes.toByteArray()
}

private val CATEGORIES = mapOf(
    "eggs" to "Œufs", "vehicles" to "Véhicules", "pet wear" to "Pet Wear", "other" to "Potions et divers", "food" to "Nourriture",
    "gifts" to "Cadeaux", "strollers" to "Poussettes", "toys" to "Jouets", "stickers" to "Stickers",
)

private fun escape(text: String) = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

/** Un pet ou un objet du classeur, désigné par son nom et sa catégorie. */
data class Item(val name: String, val type: String)

/** Un classeur normal ne déclare jamais de type de document : c'est la porte d'entrée des fichiers XML piégés. */
private fun refuseTraps(xml: ByteArray) {
    val text = String(xml, Charsets.ISO_8859_1).replace("\u0000", "")
    require("<!DOCTYPE" !in text && "<!ENTITY" !in text) { "classeur refusé" }
}

/** Ce que contient un classeur : pour chaque nom, ses values par version. Les cases vides ou illisibles sont absentes. */
fun readExcel(bytes: ByteArray): Map<Item, Map<Badges, Double>> {
    require(bytes.size <= 10_000_000) { "classeur trop gros" }
    val files = mutableMapOf<String, ByteArray>()
    var room = 50_000_000
    ZipInputStream(bytes.inputStream()).use { zip ->
        while (true) {
            val entry = zip.nextEntry ?: break
            if (entry.name.startsWith("xl/") && entry.name.endsWith(".xml") || entry.name.endsWith(".rels")) {
                require(files.size < 200) { "trop de feuilles" }
                val out = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val count = zip.read(buffer)
                    if (count < 0) break
                    room -= count
                    require(room >= 0) { "contenu trop gros" } // un petit fichier piégé peut se déplier en plusieurs gigaoctets
                    out.write(buffer, 0, count)
                }
                files[entry.name] = out.toByteArray().also(::refuseTraps)
            }
        }
    }
    val builder = DocumentBuilderFactory.newInstance().apply {
        isExpandEntityReferences = false
        runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
    }.newDocumentBuilder()
    fun open(name: String) = builder.parse(requireNotNull(files[name]) { "$name absent" }.inputStream()).documentElement
    // Selon le programme, les balises portent ou non un préfixe (« x:row »).
    fun Element.all(tag: String) = getElementsByTagName("*").let { list -> (0 until list.length).map { list.item(it) as Element } }.filter { it.tagName.substringAfter(':') == tag }
    val shared = if ("xl/sharedStrings.xml" in files) open("xl/sharedStrings.xml").all("si").map { si -> si.all("t").joinToString("") { it.textContent } } else emptyList()
    val targets = open("xl/_rels/workbook.xml.rels").all("Relationship").associate { it.getAttribute("Id") to it.getAttribute("Target") }
    val sheets = open("xl/workbook.xml").all("sheet").associate { it.getAttribute("name") to targets[it.getAttribute("r:id")] }
    fun rows(sheet: String): List<Map<Int, String>> {
        val target = requireNotNull(sheets[sheet]) { "feuille $sheet absente" }
        return open(if (target.startsWith("/")) target.drop(1) else "xl/$target").all("row").map { row ->
            var next = 0
            buildMap {
                for (cell in row.children("c")) {
                    val letters = cell.getAttribute("r").takeWhile(Char::isLetter)
                    val column = if (letters.isEmpty()) next else letters.fold(0) { sum, c -> sum * 26 + (c - 'A' + 1) } - 1
                    next = column + 1
                    val value = cell.children("v").firstOrNull()?.textContent
                    val text = when (cell.getAttribute("t")) {
                        "s" -> value?.trim()?.toIntOrNull()?.let(shared::getOrNull)
                        "inlineStr" -> cell.all("t").joinToString("") { it.textContent }
                        else -> value
                    }
                    if (!text.isNullOrBlank()) put(column, text.trim())
                }
            }
        }
    }
    fun number(text: String?) = text?.filterNot { it.isWhitespace() || it == '\u00A0' || it == '\u202F' }?.replace(',', '.')?.toDoubleOrNull()?.takeIf { it.isFinite() && it in 0.0..HIGHEST }
    return buildMap {
        val pets = rows(PET_SHEET)
        val versions = pets.firstOrNull().orEmpty().mapNotNull { (column, title) -> VERSIONS.firstOrNull { title(it).equals(title, ignoreCase = true) }?.let { column to it } }
        require(versions.isNotEmpty()) { "titres des colonnes absents" }
        for (row in pets.drop(1)) row[0]?.let { name -> put(Item(name, PETS), versions.mapNotNull { (column, badges) -> number(row[column])?.let { badges to it } }.toMap()) }
        for (row in rows(OBJECT_SHEET).drop(1)) row[0]?.let { name ->
            val type = CATEGORIES.entries.firstOrNull { it.value.equals(row[1], ignoreCase = true) || it.key.equals(row[1], ignoreCase = true) }?.key ?: "other"
            put(Item(name, type), number(row[2])?.let { mapOf(Badges() to it) }.orEmpty())
        }
    }
}

private fun Element.children(tag: String) = (0 until childNodes.length).mapNotNull { childNodes.item(it) as? Element }.filter { it.tagName.substringAfter(':') == tag }

/**
 * Tes values après tes changements dans Excel. Seules les cases modifiées depuis [before] (le classeur donné par l'app)
 * comptent : une value corrigée entre-temps dans l'app, ou mise à jour par le site, n'est pas écrasée.
 */
fun PetDatabase.withEdits(mine: List<MyValue>, before: Map<Item, Map<Badges, Double>>, after: Map<Item, Map<Badges, Double>>): List<MyValue> {
    fun Item.key() = name.lowercase() to type
    fun same(a: Double?, b: Double?) = a == b || a != null && b != null && kotlin.math.abs(a - b) <= 1e-9 * maxOf(1.0, a)
    val site = pets.associateBy { Item(it.name, it.type).key() }
    val old = before.entries.associate { it.key.key() to it.value }
    val own = mine.filter { it.id.startsWith(MyValues.OWN) }.associate { Item(it.id.removePrefix(MyValues.OWN), it.type).key() to it.id }
    val result = mine.toMutableList()
    for ((item, values) in after) {
        val previous = old[item.key()]
        val entry = site[item.key()]
        val id = entry?.id ?: own[item.key()] ?: (MyValues.OWN + item.name)
        val changed = (values.keys + previous?.keys.orEmpty()).filter { !same(values[it], previous?.get(it)) }
        for (badges in changed) {
            result.removeAll { it.id == id && it.badges == badges }
            val value = values[badges] ?: continue
            if (entry == null || !same(entry.valueOf(ValueSystem.SHARK, badges.growth, badges.fly, badges.ride), value)) result += MyValue(id, badges, value, item.type)
        }
        // Un ajout sans value garde sa ligne, en attente.
        if (entry == null && result.none { it.id == id }) result += MyValue(id, Badges(), null, item.type)
    }
    // Une ligne ajoutée par toi puis effacée disparaît ; une ligne du site revient toujours.
    val kept = after.keys.map { it.key() }.toSet()
    for (gone in old.keys - kept) own[gone]?.let { id -> result.removeAll { it.id == id } }
    return result
}

package fr.shadeleo.petvalues.desktop

import fr.shadeleo.petvalues.*
import fr.shadeleo.petvalues.Box
import java.awt.Component
import java.awt.Container
import java.awt.Point
import java.awt.Rectangle
import java.awt.Robot
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import javax.swing.JTextField
import javax.swing.SwingUtilities
import kotlin.test.*

class EditWindowTest {
    private fun pet(name: String, value: Double) = PetEntry(name, name, values = listOf(VariantValue(system = ValueSystem.SHARK, value = value)))
    private val database = PetDatabase("", 0, listOf(pet("Shadow Dragon", 868.0), pet("Shadow Dragon Ducky", 0.36))).withFrost()
    private fun all(c: Component): List<Component> = listOf(c) + ((c as? Container)?.components?.flatMap(::all) ?: emptyList())

    private fun edit(slot: SlotValue, system: ValueSystem = ValueSystem.SHARK, name: String? = null, value: String? = null, save: File? = null): Correction? {
        var result: Correction? = null
        SwingUtilities.invokeAndWait {
            val panel = EditWindow.content(slot, BufferedImage(60, 60, BufferedImage.TYPE_INT_RGB), database, system, {}, { result = it }, {})
            val fields = all(panel).filterIsInstance<JTextField>().associateBy { it.name }
            name?.let { fields.getValue("nom").text = it }
            value?.let { fields.getValue("value").text = it }
            save?.let {
                panel.setSize(panel.preferredSize); panel.doLayout()
                val image = BufferedImage(panel.width, panel.height, BufferedImage.TYPE_INT_RGB)
                panel.paint(image.graphics); ImageIO.write(image, "png", it)
            }
            fields.getValue("value").postActionEvent()
        }
        return result
    }

    private val wrong = SlotValue(Box(100, 100, 150, 150), 868.0, null, Badges(), "Shadow Dragon", shark = 868.0, id = "Shadow Dragon")

    @Test fun changerLaValue() {
        val saved = edit(wrong, value = "1 234,5", save = File("../apercu-modifier.png"))!!
        assertEquals("Shadow Dragon", saved.pet?.id); assertEquals(1234.5, saved.shark)
        assertEquals(340.0, edit(wrong, ValueSystem.FROST, value = "1")!!.shark!!, 1e-6)
        assertNull(edit(wrong, value = "abc")); assertNull(edit(wrong, value = "-3")); assertNull(edit(wrong, value = ""))
    }

    @Test fun changerLePet() {
        val saved = edit(wrong, name = "Shadow Dragon Ducky")!!
        assertEquals("Shadow Dragon Ducky", saved.pet?.id)
        assertNull(saved.shark, "la value du site suffit")
        assertNull(edit(wrong, name = "Shadow Drag"), "nom incomplet")
        val unknown = edit(SlotValue(wrong.box, null, null, null), name = "Zorglub", value = "3")!!
        assertNull(unknown.pet); assertEquals(3.0, unknown.shark); assertEquals("Zorglub", unknown.name)
    }

    @Test fun bonneCaseSousLaSouris() {
        val area = ScreenArea(Robot(), Rectangle(10, 20, 500, 500), 2.0)
        val reading = Reading(listOf(wrong), null, Box(0, 0, 900, 900))
        assertEquals(wrong, slotAt(area, reading, Point(10 + 60, 20 + 60)))
        assertNull(slotAt(area, reading, Point(10 + 45, 20 + 60)))
    }
}

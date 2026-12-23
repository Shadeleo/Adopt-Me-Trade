package fr.shadeleo.petvalues

import kotlin.test.*

class PopupInfoTest {
    @Test fun totalInconnuAfficheUnPointDInterrogation() {
        val texts = PopupInfo(evaluateTrade(listOf(12.5), listOf(null))).texts(enabled = true)
        assertEquals("? Incomplet", texts.status)
        assertEquals("Toi : 12,5    L'autre : ?", texts.totals)
    }

    @Test fun desactiveCacheLeTrade() {
        val texts = PopupInfo(evaluateTrade(listOf(1.0), listOf(9.0))).texts(enabled = false)
        assertEquals("Affichage désactivé", texts.status)
        assertEquals("Rien ne s'affiche dans le jeu", texts.totals)
        assertNull(texts.verdict)
    }

    @Test fun petsADecouvrir() {
        assertEquals("2 en « ? » : passe la souris dessus", PopupInfo(toDiscover = 2).texts(true).otherTotals)
        assertEquals("", PopupInfo(toDiscover = 2).texts(false).otherTotals)
        assertEquals("Top : Parrot, 20", PopupInfo(best = "Parrot, 20").texts(true).totals)
    }

    @Test fun sharkEtFrost() {
        val texts = PopupInfo(evaluateTrade(listOf(340.0), listOf(680.0))).texts(true)
        assertEquals("En Frost : 1 contre 2", texts.otherTotals)
        assertEquals("En Shark : 340 contre 680", PopupInfo(evaluateTrade(listOf(1.0), listOf(2.0)), system = ValueSystem.FROST).texts(true).otherTotals)
        assertEquals("", PopupInfo(evaluateTrade(listOf(1.0), listOf(null))).texts(true).otherTotals)
        assertEquals(listOf("0,00041", "0,08", "0,14", "1,75", "0", "?"), listOf(0.14 / 340, 0.08, 0.14, 1.75, 0.0, null).map(::formatAmount))
    }
}

package fr.shadeleo.petvalues

import kotlin.test.*

class TradeTest {
    private fun verdict(mine: List<Double?>, theirs: List<Double?>) = evaluateTrade(mine, theirs).verdict

    @Test fun gain() = assertEquals(Verdict.WIN, verdict(listOf(50.0), listOf(40.0, 20.0)))
    @Test fun perte() = assertEquals(Verdict.LOSE, verdict(listOf(120.0), listOf(95.0)))
    @Test fun ecartDeCinqPourCentEquitable() = assertEquals(Verdict.FAIR, verdict(listOf(100.0), listOf(95.0)))
    @Test fun ecartAuDessusDeCinqPourCent() = assertEquals(Verdict.LOSE, verdict(listOf(100.0), listOf(94.9)))
    @Test fun donnerContreRienEstUnePerte() = assertEquals(Verdict.LOSE, verdict(listOf(10.0), emptyList()))
    @Test fun tradeVideIncomplet() = assertEquals(Verdict.INCOMPLETE, verdict(emptyList(), emptyList()))

    @Test fun petInconnuNeDonneJamaisUnGain() {
        val result = evaluateTrade(listOf(1.0), listOf(1000.0, null))
        assertEquals(Verdict.INCOMPLETE, result.verdict)
        assertNull(result.theirs)
    }

    @Test fun valueInvalideIncomplete() = assertEquals(Verdict.INCOMPLETE, verdict(listOf(Double.NaN), listOf(5.0)))
}

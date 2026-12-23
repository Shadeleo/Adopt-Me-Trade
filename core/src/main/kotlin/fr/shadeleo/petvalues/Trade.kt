package fr.shadeleo.petvalues

import kotlin.math.abs
import kotlin.math.max

enum class Verdict { WIN, FAIR, LOSE, INCOMPLETE }

/** Un total est null dès qu'une value de ce côté est inconnue. */
data class TradeResult(val mine: Double?, val theirs: Double?, val verdict: Verdict)

/** Chaque liste contient une value par pet ; null signifie « pet ou value inconnu ». */
fun evaluateTrade(mine: List<Double?>, theirs: List<Double?>, fairMargin: Double = 0.05): TradeResult {
    require(fairMargin in 0.0..1.0) { "fairMargin doit être entre 0 et 1" }
    val myTotal = totalOrNull(mine)
    val theirTotal = totalOrNull(theirs)
    val verdict = when {
        myTotal == null || theirTotal == null -> Verdict.INCOMPLETE
        mine.isEmpty() && theirs.isEmpty() -> Verdict.INCOMPLETE
        // Petite tolérance pour les arrondis des nombres décimaux.
        abs(theirTotal - myTotal) <= fairMargin * max(myTotal, theirTotal) + 1e-9 -> Verdict.FAIR
        theirTotal > myTotal -> Verdict.WIN
        else -> Verdict.LOSE
    }
    return TradeResult(myTotal, theirTotal, verdict)
}

private fun totalOrNull(values: List<Double?>): Double? =
    if (values.any { it == null || !it.isFinite() || it < 0 }) null else values.sumOf { it!! }

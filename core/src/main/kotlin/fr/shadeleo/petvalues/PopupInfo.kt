package fr.shadeleo.petvalues

import java.text.NumberFormat
import java.util.Locale

data class PopupInfo(val trade: TradeResult? = null, val valuesNote: String? = null, val toDiscover: Int = 0, val system: ValueSystem = ValueSystem.SHARK, val best: String? = null)

/** [verdict] est null quand aucun trade n'est affiché. */
data class PopupTexts(val status: String, val totals: String, val otherTotals: String, val date: String, val verdict: Verdict?)

/** Textes du pop-up, identiques sur PC et Android. */
fun PopupInfo.texts(enabled: Boolean): PopupTexts {
    val shown = trade.takeIf { enabled }
    return PopupTexts(
        status = when (shown?.verdict) {
            Verdict.WIN -> "▲ Tu gagnes"
            Verdict.FAIR -> "= Équitable"
            Verdict.LOSE -> "▼ Tu perds"
            Verdict.INCOMPLETE -> "? Incomplet"
            null -> if (enabled) (if (best != null || toDiscover > 0) "Inventaire ouvert" else "Prêt") else "Affichage désactivé"
        },
        totals = when {
            shown != null -> "Toi : ${formatAmount(shown.mine)}    L'autre : ${formatAmount(shown.theirs)}"
            !enabled -> "Rien ne s'affiche dans le jeu"
            best != null -> "Top : $best"
            toDiscover > 0 -> ""
            else -> "Ouvre ton sac ou un trade"
        },
        otherTotals = shown?.takeIf { it.mine != null && it.theirs != null }?.let {
            val (name, factor) = if (system == ValueSystem.SHARK) "Frost" to 1 / SHARK_PER_FROST else "Shark" to SHARK_PER_FROST
            "En $name : ${formatAmount(it.mine!! * factor)} contre ${formatAmount(it.theirs!! * factor)}"
        } ?: if (enabled && shown == null && toDiscover > 0) "$toDiscover en « ? » : passe la souris dessus" else "",
        date = valuesNote ?: "Values pas encore disponibles",
        verdict = shown?.verdict,
    )
}

/** Version courte pour les étiquettes : plus la value est grande, moins les décimales comptent. */
fun shortAmount(value: Double?): String = when {
    value == null -> "?"
    value >= 100 -> Math.round(value).toString()
    value >= 10 -> formatAmount(Math.round(value * 10) / 10.0)
    value > 0 && value < 0.01 -> formatAmount(value)
    else -> formatAmount(Math.round(value * 100) / 100.0)
}

fun formatAmount(value: Double?): String =
    value?.let {
        // Les petites values Frost gardent deux chiffres utiles : 0,00041 plutôt que 0.
        if (it > 0 && it < 0.1) it.toBigDecimal().round(java.math.MathContext(2)).toDouble() else it
    }?.let { NumberFormat.getNumberInstance(Locale.FRANCE).apply { maximumFractionDigits = if (it < 0.1) 7 else 2 }.format(it) } ?: "?"

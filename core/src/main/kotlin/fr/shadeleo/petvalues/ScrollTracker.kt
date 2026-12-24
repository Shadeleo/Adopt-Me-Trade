package fr.shadeleo.petvalues

import kotlin.math.abs

/**
 * Suit le défilement du sac et devine où il sera quand l'écran s'affichera vraiment : entre l'image lue et nos étiquettes
 * dessinées, il se passe toujours quelques centièmes de seconde. Les temps sont en nanosecondes, les places en pixels.
 */
class ScrollTracker {
    private class Sample(val at: Long, val y: Double)
    private val samples = ArrayDeque<Sample>()
    private var labels = emptyList<SlotValue>()
    private var y = 0.0

    fun reset() { samples.clear(); labels = emptyList(); y = 0.0 }

    /** Les étiquettes trouvées dans une image du jeu prise à l'instant [at]. */
    fun update(now: List<SlotValue>, at: Long) {
        val before = samples.lastOrNull()
        if (before != null && at <= before.at) { labels = now; return }
        val shift = shift(labels, now)
        labels = now
        if (shift == null || before != null && at - before.at > PAUSE) samples.clear()
        y += shift ?: 0
        samples.addLast(Sample(at, y))
        while (samples.size > 2 && at - samples.first().at > WINDOW) samples.removeFirst()
    }

    /** Vitesse en pixels par nanoseconde ; 0 si le sac ne bouge pas vraiment. */
    private fun speed(): Double {
        if (samples.size < 2) return 0.0
        val end = samples.last().at
        val t = samples.sumOf { (it.at - end).toDouble() } / samples.size; val m = samples.sumOf { it.y } / samples.size
        val spread = samples.sumOf { ((it.at - end) - t).let { d -> d * d } }
        if (spread <= 0) return 0.0
        val speed = samples.sumOf { ((it.at - end) - t) * (it.y - m) } / spread
        return if (abs(speed) < SLOWEST) 0.0 else speed
    }

    val moving get() = speed() != 0.0

    /** De combien avancer les étiquettes pour un affichage à l'instant [at]. Sans nouvelle image, elles reviennent à la dernière place sûre. */
    fun ahead(at: Long): Double {
        val last = samples.lastOrNull() ?: return 0.0
        val wait = at - last.at
        if (wait <= 0 || wait >= 2 * LEAD) return 0.0
        val lead = if (wait <= LEAD) wait.toDouble() else LEAD * (1 - (wait - LEAD) / LEAD.toDouble()).coerceAtLeast(0.0)
        return speed() * lead * TRUST
    }

    companion object {
        private const val WINDOW = 55_000_000L
        private const val PAUSE = 150_000_000L
        private const val LEAD = 70_000_000L
        /** Un doigt ralentit plus souvent qu'il n'accélère : viser un peu court évite de dépasser. */
        private const val TRUST = 0.85
        private const val SLOWEST = 30 / 1e9

        /** De combien le sac a glissé entre deux lectures, null si plus rien n'est reconnaissable. */
        fun shift(before: List<SlotValue>, now: List<SlotValue>): Int? {
            val votes = HashMap<Int, Int>()
            for (old in before) if (old.id != null) for (new in now)
                if (new.id == old.id && new.box.x == old.box.x && new.badges == old.badges) votes.merge(new.box.y - old.box.y, 1, Int::plus)
            // À égalité, le plus petit mouvement : deux pets identiques dans une colonne ne font pas sauter d'une ligne.
            return votes.maxWithOrNull(compareBy({ it.value }, { -abs(it.key) }))?.key
        }
    }
}

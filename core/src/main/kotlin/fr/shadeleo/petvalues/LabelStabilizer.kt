package fr.shadeleo.petvalues

import kotlin.math.abs

/**
 * Évite les clignotements : chaque pet est suivi séparément. Une étiquette apparaît après deux lectures
 * au même endroit et ne disparaît qu'après trois lectures sans ce pet, sauf si tout a bougé.
 */
class LabelStabilizer {
    private class Track(var slot: SlotValue, var seen: Int = 1, var missed: Int = 0, var unknown: Int = 0)

    private var tracks = mutableListOf<Track>()
    private var last: Reading? = null
    private var missedScreens = 0
    /** Vrai si la dernière lecture contredit ce qui est affiché : il faut relire tout de suite pour trancher. */
    val doubtful get() = tracks.any { it.missed > 0 || it.unknown > 0 }

    /** [reading] est null si rien n'a été trouvé. Renvoie ce qu'il faut afficher, ou null s'il faut tout enlever. */
    fun update(reading: Reading?): Reading? {
        if (reading == null) {
            if (last == null || ++missedScreens >= PATIENCE) { reset(); return null }
            return shown()
        }
        missedScreens = 0
        last = reading
        val fresh = reading.labels.toMutableList()
        val lost = mutableListOf<Track>()
        for (track in tracks) {
            val match = fresh.firstOrNull { near(it.box, track.slot.box) }
            if (match == null) { lost += track; continue }
            fresh -= match
            track.seen++
            track.missed = 0
            // Une value connue ne redevient « ? » que si ça dure.
            if (match.value == null && track.slot.value != null && ++track.unknown < PATIENCE) continue
            track.unknown = 0
            track.slot = match.copy(box = track.slot.box)
        }
        // Défilement ou fenêtre déplacée : les anciennes positions ne valent plus rien.
        val moved = lost.size * 2 > tracks.size && fresh.isNotEmpty()
        lost.forEach { if (moved || ++it.missed >= PATIENCE) tracks.remove(it) }
        fresh.forEach { tracks += Track(it) }
        return shown()
    }

    fun reset() {
        tracks = mutableListOf()
        last = null
        missedScreens = 0
    }

    /** Le total suit les pets stabilisés : une lecture ratée ne fait pas clignoter le verdict. */
    private fun shown(): Reading {
        val screen = last!!
        fun side(mine: Boolean) = tracks.map { it.slot }.filter { it.mine == mine }.map { it.value }
        return screen.copy(
            labels = tracks.filter { it.seen >= 2 }.map { it.slot },
            trade = screen.trade?.let { evaluateTrade(side(true), side(false)) },
            settling = tracks.any { it.seen < 2 },
        )
    }
    private fun near(a: Box, b: Box) = abs(a.x - b.x) <= 4 && abs(a.y - b.y) <= 4 && abs(a.width - b.width) <= 4

    private companion object { const val PATIENCE = 3 }
}

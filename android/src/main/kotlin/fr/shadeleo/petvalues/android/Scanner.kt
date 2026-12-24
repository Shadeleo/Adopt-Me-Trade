package fr.shadeleo.petvalues.android

import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import fr.shadeleo.petvalues.*
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.min

/**
 * Lit les images du jeu et dit quoi afficher. Rien n'est enregistré ni envoyé.
 * [onReading] reçoit null quand il n'y a plus ni sac ni trade ; les places sont en pixels de l'écran.
 * Son deuxième paramètre est faux tant que le sac défile et que les places ne sont pas sûres ; le troisième est l'instant de l'image.
 */
class Scanner(private val eye: Eye, private val active: () -> Boolean, private val onReading: (Reading?, Boolean, Long) -> Unit) {
    private val thread = HandlerThread("lecture", Process.THREAD_PRIORITY_DISPLAY).apply { start() }
    private val handler = Handler(thread.looper)
    private val worker = Executors.newFixedThreadPool((Runtime.getRuntime().availableProcessors() / 3).coerceIn(1, 3)) { task ->
        // La recherche des nouveaux pets ne doit jamais ralentir le suivi du défilement.
        Thread { Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND); task.run() }
    }
    private val stabilizer = LabelStabilizer()
    private var readers = mutableMapOf<Set<String>?, GridReader>()
    @Volatile private var appraiser: Appraiser? = null
    private var scale = 1.0
    private var left = 0
    private var top = 0
    @Volatile private var frame: Frame? = null
    private var grid: Grid? = null
    private var area = Box(0, 0, 0, 0)
    private var lost = 0
    private var progress = -1
    private var searchedAt = 0L
    private var showing = false

    fun use(next: Appraiser) = handler.post {
        appraiser = next
        readers.values.forEach { it.use(next) }
        progress = -1
    }

    fun start() = handler.post { eye.start(handler, ::hurry); step() }

    fun stop() {
        handler.removeCallbacksAndMessages(null)
        handler.post { eye.stop(); worker.shutdown(); thread.quitSafely() }
    }

    private val loop = Runnable { step() }
    /** Sac ouvert : chaque image est lue dès qu'elle arrive. Le reste du temps, quelques-unes par seconde suffisent. */
    private fun hurry() { if (grid != null && !paused) { handler.removeCallbacks(loop); step() } }

    /** Pendant une correction, le clavier et la fenêtre cachent le jeu : on garde ce qui est affiché. */
    @Volatile var paused = false

    /** Les places des cases n'ont pas bougé entre les deux dernières images. */
    private var still = true
    private var boxes = emptyList<Box>()

    private fun step() {
        if (paused || !active()) {
            if (!paused) forget()
            handler.postDelayed(loop, if (paused) 100 else 250)
            return
        }
        // Android n'envoie une image que si l'écran change : sans nouvelle image, on ne relit que si une analyse vient de finir.
        val shot = eye.next(busy = if (eye.fast) grid != null else showing || stabilizing)
        val fresh = shot?.frame
        if (shot != null) {
            val before = frame
            if (before != null && (before.width != shot.frame.width || before.height != shot.frame.height) || scale != shot.scale || left != shot.left || top != shot.top) { forget(); frame = null }
            scale = shot.scale; left = shot.left; top = shot.top
            if (!shot.clean) behind(shot.frame)
            frame = shot.frame; at = shot.at
            ours = !shot.clean
        }
        val seen = frame
        val reader = grid?.let { reader(it.types) }
        when {
            appraiser == null -> forget()
            seen == null -> {}
            fresh != null || reader != null && reader.progress.get() != progress || grid == null && stabilizing -> read(seen, fresh != null)
        }
        handler.removeCallbacks(loop)
        handler.postDelayed(loop, if (!eye.fast || grid != null) 25 else if (showing || stabilizing) 60 else 150)
    }
    private var at = 0L
    /** Nos fenêtres sont dans la dernière image. */
    private var ours = true

    /** Places de nos propres fenêtres à l'écran, à mettre à jour avant de les montrer ou de les déplacer. */
    @Volatile var covers: List<Box> = emptyList()
    private fun Box.small() = Box(((x - left) / scale).toInt() - 2, ((y - top) / scale).toInt() - 2, (width / scale).toInt() + 5, (height / scale).toInt() + 5)
    private fun touches(a: Box, b: Box) = a.x < b.right && b.x < a.right && a.y < b.bottom && b.y < a.bottom

    /**
     * Notre pop-up cache souvent un bout du sac : on remet ce qu'il y avait derrière, pour que le sac reste reconnu.
     * Seulement autour des cases, là où rien ne bouge : une case cachée n'est jamais inventée.
     */
    private fun behind(now: Frame) {
        val open = grid ?: return
        val before = frame?.takeIf { it.width == now.width && it.height == now.height } ?: return
        val covers = covers.map { it.small() }.filter { touches(it, area) }
        if (covers.isEmpty()) return
        fun around(x: Int, y: Int) = x !in open.zone.x until open.zone.right || y !in open.zone.y until open.zone.bottom
        var seen = 0; var changed = 0
        for (y in max(0, area.y) until min(now.height, area.bottom) step 7) for (x in max(0, area.x) until min(now.width, area.right) step 7) {
            if (!around(x, y) || covers.any { x in it.x until it.right && y in it.y until it.bottom }) continue
            val a = before.pixels[y * now.width + x]; val b = now.pixels[y * now.width + x]
            seen++
            if (kotlin.math.abs((a shr 8 and 0xFF) - (b shr 8 and 0xFF)) > 24 || kotlin.math.abs((a and 0xFF) - (b and 0xFF)) > 24) changed++
        }
        if (seen < 50 || changed * 3 > seen) return // le sac vient de se fermer, ou il est presque tout caché
        for (it in covers) for (y in max(0, it.y) until min(now.height, it.bottom)) for (x in max(0, it.x) until min(now.width, it.right))
            if (around(x, y)) now.pixels[y * now.width + x] = before.pixels[y * now.width + x]
    }

    private var stabilizing = false
    /** Le sac vu à l'image précédente, pas encore confirmé. */
    private var opening: Grid? = null
    private var checkedAt = 0L
    private var last: Reading? = null

    private fun reader(types: Set<String>?) = readers.getOrPut(types) { GridReader(appraiser!!, types, worker) }

    private fun read(seen: Frame, fresh: Boolean) {
        val open = grid
        if (open != null) {
            // Le sac a pu glisser, ou changer de taille avec l'écran : sa place est vérifiée régulièrement.
            // (jamais en plein défilement : ce contrôle est long et ferait un à-coup)
            if (fresh && (!eye.fast || calm > 6) && System.nanoTime() - checkedAt > 900_000_000) {
                checkedAt = System.nanoTime()
                val now = detectScreen(seen) as? GameScreen.Inventory
                val place = now?.grid
                if (place == null || place.samePlace(open)) opening = null
                else if (opening?.samePlace(place) != true) { opening = place; checkedAt = 0 } // une seule lecture peut se tromper
                else {
                    opening = null; grid = place; area = now.area; lost = 0; boxes = emptyList(); still = true
                    return bag(seen, place, true)
                }
            }
            when (open.tab(seen)) {
                Grid.Tab.OPEN -> { lost = 0; return bag(seen, open, fresh) }
                Grid.Tab.CHANGED -> open.switched(seen)?.let { grid = it; lost = 0; return bag(seen, it, fresh) }
                Grid.Tab.HIDDEN -> if (!gone(seen) && ++lost < 2) return
            }
            grid = null
        }
        val now = System.nanoTime()
        if (now - searchedAt < 120_000_000) { stabilizing = true; return }
        // Tout est connu et rien ne bouge : une relecture de temps en temps suffit.
        val rest = if (read?.second?.labels?.all { it.value != null } == true) 5_000_000_000 else 1_500_000_000
        if (now - searchedAt < rest && same(seen)) return
        searchedAt = now
        val screen = detectScreen(seen)
        // Avant de reconnaître les pets, ce qui n'est plus à l'écran s'efface.
        if (gone(seen)) { forget(); if (screen == null) return }
        if (screen is GameScreen.Inventory && screen.grid != null) {
            // Le sac s'ouvre en grandissant : on attend de le voir deux fois au même endroit, sinon tout serait décalé.
            val before = opening
            if (fresh || before == null) opening = screen.grid
            if (!fresh || before?.samePlace(screen.grid!!) != true) { stabilizing = true; return }
            opening = null; checkedAt = now
            grid = screen.grid; area = screen.area; lost = 0; stabilizing = false
            stabilizer.reset()
            return bag(seen, screen.grid!!, true)
        }
        opening = null
        val result = stabilizer.update(appraiser!!.read(seen, screen))
        stabilizing = result != null && (result.settling || stabilizer.doubtful) || screen == null && result != null
        if (result == null) forget() else if (!result.settling) publish(result)
        if (screen != null && result?.settling == false) shown = seen to result.area
        read = if (result?.trade != null && !result.settling && !stabilizer.doubtful) seen to result else null
    }

    /** Dernière image dont les étiquettes sont affichées, et sa partie utile. */
    private var shown: Pair<Frame, Box>? = null

    /** L'écran montre autre chose : garder les anciennes étiquettes mettrait une value sur le mauvais pet. */
    private fun gone(now: Frame): Boolean {
        val (before, zone) = shown ?: return false
        if (before.width != now.width || before.height != now.height) return true
        val covers = if (ours) covers.map { it.small() } else emptyList()
        var seen = 0; var changed = 0
        for (y in max(0, zone.y) until min(now.height, zone.bottom) step 7) for (x in max(0, zone.x) until min(now.width, zone.right) step 7) {
            if (covers.any { x in it.x until it.right && y in it.y until it.bottom }) continue
            val a = before.pixels[y * now.width + x]; val b = now.pixels[y * now.width + x]
            seen++
            if (kotlin.math.abs((a shr 8 and 0xFF) - (b shr 8 and 0xFF)) > 24 || kotlin.math.abs((a and 0xFF) - (b and 0xFF)) > 24) changed++
        }
        return changed * 4 > seen
    }

    /** Dernier trade lu, avec son image. */
    private var read: Pair<Frame, Reading>? = null

    /** Rien n'a bougé dans le trade, à part nos étiquettes : le relire en entier ne servirait qu'à vider la batterie. */
    private fun same(now: Frame): Boolean {
        val (before, reading) = read ?: return false
        if (before.width != now.width || before.height != now.height) return false
        val ours = reading.labels.map { labelZone(it.box) }
        val zone = reading.area
        var changed = 0
        for (y in max(0, zone.y) until min(now.height, zone.bottom) step 6) for (x in max(0, zone.x) until min(now.width, zone.right) step 6) {
            val a = before.pixels[y * now.width + x]; val b = now.pixels[y * now.width + x]
            if (a == b || kotlin.math.abs((a shr 8 and 0xFF) - (b shr 8 and 0xFF)) < 12 && kotlin.math.abs((a and 0xFF) - (b and 0xFF)) < 12) continue
            if (ours.none { x in it.x - 2..it.right + 2 && y in it.y - 2..it.bottom + 2 } && ++changed > 4) return false
        }
        return true
    }

    private fun bag(seen: Frame, open: Grid, fresh: Boolean) {
        val reader = reader(open.types)
        progress = reader.progress.get()
        val covers = if (ours) covers.map { it.small() } else emptyList()
        val found = reader.read(seen, open)
        shown = seen to area
        if (fresh) {
            val now = found.map { it.box }
            still = boxes.isEmpty() || settled(boxes, now)
            calm = if (still) calm + 1 else 0
            boxes = now
        }
        publish(Reading(found.filter { slot -> covers.none { touches(it, slot.box) } }, null, area, open, open.petsTab, types = open.types, window = open.window), still || eye.fast)
    }

    private fun publish(reading: Reading, still: Boolean = true) {
        fun Box.real() = Box(left + (x * scale).toInt(), top + (y * scale).toInt(), (width * scale).toInt(), (height * scale).toInt())
        val before = last?.labels.orEmpty().map { it.box }
        // En mode fluide, retenir une étiquette sur son ancienne place la ferait avancer par à-coups.
        fun Box.held() = if (eye.fast && reading.trade == null) real() else steady(real(), before)
        val next = reading.copy(labels = reading.labels.map { it.copy(box = it.box.held(), print = null) }, area = last?.area?.let { steady(reading.area.real(), listOf(it)) } ?: reading.area.real(), grid = null, window = reading.window?.real())
        prints = reading.labels.associate { it.box.held() to it.print }
        // Deux lectures identiques disent aussi que le défilement s'est arrêté.
        repeats = if (showing && next == last && still == lastStill) repeats + 1 else 0
        if (repeats > if (eye.fast) 5 else 0) return
        last = next; lastStill = still; showing = true
        onReading(next, still, at)
    }

    private var lastStill = true
    private var repeats = 0
    /** Nombre d'images de suite où le sac n'a pas bougé. */
    private var calm = 0

    /** Ce qu'il faut pour apprendre un pet : son empreinte et son image, retrouvées par sa place à l'écran. */
    @Volatile private var prints: Map<Box, Fingerprint?> = emptyMap()
    fun print(box: Box) = prints[box]
    fun picture(box: Box): android.graphics.Bitmap? {
        val seen = frame ?: return null
        val x = ((box.x - left) / scale).toInt().coerceIn(0, seen.width - 1); val y = ((box.y - top) / scale).toInt().coerceIn(0, seen.height - 1)
        val w = min((box.width / scale).toInt(), seen.width - x); val h = min((box.height / scale).toInt(), seen.height - y)
        return if (w < 1 || h < 1) null else android.graphics.Bitmap.createBitmap(seen.pixels, y * seen.width + x, seen.width, w, h, android.graphics.Bitmap.Config.ARGB_8888)
    }

    private fun forget() {
        grid = null; opening = null
        stabilizer.reset()
        last = null; read = null; shown = null; stabilizing = false; boxes = emptyList(); still = true
        if (showing) { showing = false; onReading(null, true, at) }
    }
}

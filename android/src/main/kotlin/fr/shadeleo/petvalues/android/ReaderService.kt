package fr.shadeleo.petvalues.android

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo
import java.util.concurrent.ConcurrentHashMap

/**
 * Lit Roblox et s'allume tout seul quand le jeu s'ouvre. Hors du jeu, il ne capture rien et n'affiche rien.
 * Il ne regarde que le nom de l'app au premier plan : ni textes, ni clavier. Il n'appuie jamais à la place du joueur.
 */
class ReaderService : AccessibilityService() {
    private val main = Handler(Looper.getMainLooper())
    private var popup: Popup? = null
    private val names = ConcurrentHashMap<Int, String>()
    private val lock by lazy { getSystemService(KeyguardManager::class.java) }
    private val power by lazy { getSystemService(PowerManager::class.java) }
    /** Fermé avec la croix : ne revient pas avant la prochaine ouverture du jeu. */
    private var closed = false
    private var inside = false
    private var missing = 0

    override fun onServiceConnected() {
        super.onServiceConnected()
        active = this
        look.run()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && event.windowId >= 0) event.packageName?.let { names[event.windowId] = it.toString() }
        main.removeCallbacks(look); main.post(look)
    }
    override fun onInterrupt() = Unit
    override fun onConfigurationChanged(newConfig: Configuration) { super.onConfigurationChanged(newConfig); popup?.turned(); main.post(look) }

    /** Le jeu est-il devant ? Revu à chaque changement de fenêtre, et de temps en temps pendant qu'il est ouvert. */
    private val look: Runnable = object : Runnable {
        override fun run() {
            main.removeCallbacks(this)
            if (inside && !power.isInteractive) { // écran éteint : tout s'arrête, et reprend au réveil si le jeu est encore là
                popup?.close(); popup = null
                main.postDelayed(this, 1_000)
                return
            }
            if (find() != null) {
                missing = 0; inside = true; seenAt = SystemClock.elapsedRealtime()
                if (!closed && popup == null) open()
                if (popup != null) ask()
            } else if (inside && ++missing >= 2) { // une seule absence peut être une animation : les captures, elles, s'arrêtent tout de suite
                inside = false; missing = 0; closed = false
                popup?.close(); popup = null
                names.clear()
            }
            // Le jeu est quitté pour de bon : l'accord de partage est rendu, et sera redemandé la prochaine fois.
            val away = SystemClock.elapsedRealtime() - seenAt > AWAY
            if (!inside && away) { asked = false; if (Share.now != null) Share.stop(this@ReaderService) }
            if (inside) main.postDelayed(this, if (missing > 0) 250 else 1_000) else if (!away) main.postDelayed(this, 5_000)
        }
    }

    /** Le jeu, s'il est devant à cet instant. */
    private fun find(): Game? {
        val all = try { windows } catch (_: RuntimeException) { return null }
        // Les fenêtres vont de la plus haute à la plus basse : seule la première app compte.
        val at = all.indexOfFirst { it.type == AccessibilityWindowInfo.TYPE_APPLICATION && !it.isInPictureInPictureMode }
        val top = all.getOrNull(at) ?: return null
        val name = names[top.id] ?: top.root?.packageName?.toString()?.also { names[top.id] = it } ?: return null
        if (name !in GAMES || lock.isKeyguardLocked || !power.isInteractive) return null
        val bounds = Rect().also(top::getBoundsInScreen)
        return if (bounds.isEmpty) null else Game(top.id, bounds, all.take(at).none { covers(it, bounds) })
    }

    /** Une notification, un clavier ou une vidéo flottante sur le jeu. Les barres d'Android et la poignée du bord ne cachent presque rien. */
    private fun covers(window: AccessibilityWindowInfo, game: Rect): Boolean {
        if (window.type == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY) return false
        val common = Rect().also(window::getBoundsInScreen)
        return common.intersect(game) && common.width().toLong() * common.height() * 100 > game.width().toLong() * game.height() * 4
    }

    private var seenAt = -AWAY
    /** La question du partage n'est posée qu'une fois par partie : un refus est respecté. */
    private var asked = false
    /** Le jeu va s'ouvrir : lui laisser le temps, avant de croire qu'il est quitté. */
    private fun expect() { seenAt = SystemClock.elapsedRealtime(); main.post(look) }

    private fun ask() {
        if (asked || Share.now != null || !Share.wanted(this)) return
        asked = true
        startActivity(Intent(this, ShareActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION))
    }

    private fun eye() = Share.now?.let { ShareEye(this, it, ::find) } ?: ShotEye(this, ::find)
    private fun open() { popup = Popup(this, ::quit).apply { begin(eye()) } }

    private fun quit() { closed = true; popup?.close(); popup = null; Share.stop(this) }

    override fun onUnbind(intent: Intent?): Boolean { stop(); return super.onUnbind(intent) }
    override fun onDestroy() { stop(); super.onDestroy() }
    private fun stop() {
        Share.stop(this)
        main.removeCallbacksAndMessages(null)
        popup?.close(); popup = null
        if (active === this) active = null
    }

    companion object {
        private var active: ReaderService? = null

        /** Le joueur l'a-t-il activé dans les réglages d'Android ? */
        fun allowed(context: Context): Boolean {
            if (active != null) return true
            val on = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
            val me = ComponentName(context, ReaderService::class.java)
            return on.split(':').any { ComponentName.unflattenFromString(it) == me }
        }

        /** Le bouton Jouer fait revenir un pop-up fermé avec la croix. [asked] : la question du partage vient d'être posée. */
        fun reopen(asked: Boolean) { active?.apply { closed = false; this.asked = asked; expect() } }

        /** Le partage vient de commencer ou de s'arrêter. Arrêté par l'écran éteint, il sera redemandé ; arrêté par le joueur, non. */
        fun shared() { active?.apply {
            if (Share.now == null && (!power.isInteractive || lock.isKeyguardLocked)) asked = false
            expect()
            popup?.begin(eye())
        } }

        private const val AWAY = 60_000L
    }
}

package fr.shadeleo.petvalues.android

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.res.Configuration
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo
import java.util.concurrent.ConcurrentHashMap

/**
 * Lit Roblox sans partage d'écran, et s'allume tout seul quand le jeu s'ouvre. Hors du jeu, il ne capture rien.
 * Il ne regarde que le nom de l'app au premier plan : ni textes, ni clavier. Il n'appuie jamais à la place du joueur.
 */
class ReaderService : AccessibilityService(), Popup.Host {
    private val main = Handler(Looper.getMainLooper())
    private var popup: Popup? = null
    @Volatile private var game: ShotEye.Game? = null
    private val names = ConcurrentHashMap<Int, String>()
    /** Fermé avec la croix : ne revient pas avant la prochaine ouverture du jeu. */
    private var closed = false

    override fun onServiceConnected() {
        super.onServiceConnected()
        active = this
        look.run()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) event.packageName?.let { if (event.windowId >= 0) names[event.windowId] = it.toString() }
        main.removeCallbacks(look); main.post(look)
    }
    override fun onInterrupt() = Unit
    override fun onConfigurationChanged(newConfig: Configuration) { super.onConfigurationChanged(newConfig); popup?.turned(); main.post(look) }

    private var missing = 0
    /** Le jeu est-il devant ? Revu à chaque changement de fenêtre, et de temps en temps pendant qu'il est ouvert. */
    private val look: Runnable = object : Runnable {
        override fun run() {
            main.removeCallbacks(this)
            if (Build.VERSION.SDK_INT < 30) return
            val now = find()
            if (now != null) {
                missing = 0
                game = now
                if (!closed && popup == null) open()
            } else if (game != null && ++missing >= 2) { // une seule absence peut être une animation
                game = null; missing = 0; closed = false
                popup?.close(); popup = null
            }
            if (game != null) main.postDelayed(this, if (missing > 0) 250 else 1_000)
        }
    }

    private fun find(): ShotEye.Game? {
        val all = try { windows } catch (error: RuntimeException) { return null }
        // Les fenêtres vont de la plus haute à la plus basse : seule la première app compte.
        val top = all.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_APPLICATION && !it.isInPictureInPictureMode } ?: return null
        val name = names[top.id] ?: top.root?.packageName?.toString()?.also { names[top.id] = it } ?: return null
        if (name !in GAMES && !(name == packageName && top.title?.toString() == TEST)) return null
        val bounds = Rect().also(top::getBoundsInScreen)
        return if (bounds.isEmpty) null else ShotEye.Game(top.id, bounds)
    }

    private fun open() {
        popup = Popup(this, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, this).apply {
            begin(ShotEye(this@ReaderService) { game })
            setVisible(true)
        }
    }

    override fun quit() { closed = true; popup?.close(); popup = null }
    override fun restart() = Unit
    override fun changed() = Unit

    override fun onUnbind(intent: android.content.Intent?): Boolean { stop(); return super.onUnbind(intent) }
    override fun onDestroy() { stop(); super.onDestroy() }
    private fun stop() {
        main.removeCallbacksAndMessages(null)
        popup?.close(); popup = null; game = null
        if (active === this) active = null
    }

    companion object {
        private var active: ReaderService? = null
        private val GAMES = setOf("com.roblox.client", "com.roblox.client.vnggames")
        /** Titre de l'écran d'essai, qui n'existe que dans la version de développement. */
        const val TEST = "Essai du jeu"

        /** Le joueur l'a-t-il activé dans les réglages d'Android ? */
        fun allowed(context: Context): Boolean {
            if (active != null) return true
            val on = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
            val me = ComponentName(context, ReaderService::class.java)
            return on.split(':').any { ComponentName.unflattenFromString(it) == me }
        }

        /** Le bouton Jouer fait revenir un pop-up fermé avec la croix. */
        fun reopen() { active?.closed = false }
    }
}

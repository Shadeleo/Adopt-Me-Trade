package fr.shadeleo.petvalues.android

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.view.Surface

/**
 * L'accord donné par le joueur pour voir l'écran en continu : le mode fluide. Android ne permet qu'un seul écran virtuel par accord,
 * il est donc gardé ici. Hors du jeu il n'a pas de surface : Android n'envoie alors plus aucune image.
 */
class Share(private val projection: MediaProjection) {
    private var display: VirtualDisplay? = null

    /** Envoie l'écran vers [surface]. Faux si l'accord vient d'être retiré. */
    @Synchronized fun show(surface: Surface, width: Int, height: Int, density: Int): Boolean = try {
        display?.apply { resize(width, height, density); this.surface = surface } ?: run {
            display = projection.createVirtualDisplay("lecture", width, height, density, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, surface, null, null)
        }
        true
    } catch (error: SecurityException) {
        android.util.Log.w("Values", "Partage arrêté", error)
        false
    }

    @Synchronized fun hide() { display?.surface = null }
    @Synchronized fun end() { display?.release(); display = null }

    companion object {
        @Volatile var now: Share? = null

        private fun prefs(context: Context) = context.getSharedPreferences("popup", Context.MODE_PRIVATE)
        /** Mode fluide choisi par le joueur. Sinon, mode live : sans partage d'écran, mais trois images par seconde. */
        fun wanted(context: Context) = prefs(context).getBoolean("fluide", true)
        fun want(context: Context, yes: Boolean) = prefs(context).edit().putBoolean("fluide", yes).apply()
        fun stop(context: Context) { context.stopService(Intent(context, ShareService::class.java)) }
    }
}

/** Android exige un service visible pendant tout le partage. Il ne fait que tenir l'accord ; tout le reste est dans [ReaderService]. */
class ShareService : Service() {
    private var projection: MediaProjection? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(CHANNEL, "Mode fluide", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 1, Intent(this, ShareService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE)
        startForeground(1, Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_notification).setContentTitle("Values Adopt Me")
            .setContentText("Mode fluide : suit ton sac dans Roblox").setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Arrêter", stop).build()).build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        @Suppress("DEPRECATION") val consent = intent?.getParcelableExtra<Intent>(CONSENT)
        if (consent == null || intent.action == STOP) { stopSelf(); return START_NOT_STICKY }
        end()
        val shared = try { getSystemService(MediaProjectionManager::class.java).getMediaProjection(Activity.RESULT_OK, consent) } catch (error: SecurityException) {
            android.util.Log.w("Values", "Accord périmé", error); null
        }
        if (shared == null) { stopSelf(); return START_NOT_STICKY }
        projection = shared
        shared.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { if (projection === shared) stopSelf() }
        }, Handler(mainLooper))
        Share.now = Share(shared)
        ReaderService.shared()
        return START_NOT_STICKY // l'accord ne sert qu'une fois : rien à reprendre
    }

    private fun end() {
        val shared = projection ?: return
        projection = null
        Share.now.also { Share.now = null }?.end()
        shared.stop()
    }

    override fun onDestroy() { end(); ReaderService.shared(); super.onDestroy() }

    companion object {
        private const val CHANNEL = "fluide"
        private const val STOP = "arreter"
        const val CONSENT = "accord"
    }
}

/** Affiche la question d'Android « Partager l'écran ? », sans rien autour, puis rend la main au jeu. */
class ShareActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) return
        val manager = getSystemService(MediaProjectionManager::class.java)
        // L'écran entier : le partage d'une seule app est cadré différemment selon les téléphones. Hors du jeu, rien n'est reçu.
        @Suppress("DEPRECATION")
        startActivityForResult(if (Build.VERSION.SDK_INT >= 34) manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay()) else manager.createScreenCaptureIntent(), 1)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        if (result == RESULT_OK && data != null) startForegroundService(Intent(this, ShareService::class.java).putExtra(ShareService.CONSENT, data))
        if (intent.getBooleanExtra(PLAY, false)) game(this)?.let(::startActivity)
        finish()
        @Suppress("DEPRECATION") overridePendingTransition(0, 0)
    }

    companion object {
        const val PLAY = "jouer"
        fun game(context: Context) = GAMES.firstNotNullOfOrNull(context.packageManager::getLaunchIntentForPackage)
    }
}

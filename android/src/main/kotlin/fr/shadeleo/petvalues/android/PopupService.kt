package fr.shadeleo.petvalues.android

import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.provider.Settings
import android.view.WindowManager

/** L'autre méthode : le pop-up avec le partage d'écran d'Android. Sert avant Android 11, ou si le joueur préfère. */
class PopupService : Service(), Popup.Host {
    private var popup: Popup? = null
    private var projection: MediaProjection? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        running = true
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Pop-up", NotificationManager.IMPORTANCE_LOW))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // L'accord du joueur pour lire l'écran ne sert qu'une fois : il est redemandé à chaque lancement.
        @Suppress("DEPRECATION") val consent = intent?.getParcelableExtra<Intent>(CONSENT)
        startInForeground(reading = consent != null || projection != null)
        if (!Settings.canDrawOverlays(this) || intent?.action == STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        val shown = popup ?: Popup(this, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, this).also { popup = it }
        if (consent != null) share(shown, consent)
        when (intent?.action) {
            SHOW -> shown.setVisible(true)
            HIDE -> shown.setVisible(false)
            TOGGLE -> shown.toggle()
            else -> shown.setVisible(getSharedPreferences("popup", MODE_PRIVATE).getBoolean("visible", true)) // relancé par Android
        }
        return START_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) { super.onConfigurationChanged(newConfig); popup?.turned() }

    private fun share(popup: Popup, consent: Intent) {
        endShare()
        val shared = getSystemService(MediaProjectionManager::class.java).getMediaProjection(Activity.RESULT_OK, consent) ?: return
        projection = shared
        shared.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { if (projection === shared) { endShare(); startInForeground() } }
        }, Handler(mainLooper))
        popup.begin(SharedEye(this, shared, popup::screen))
    }

    private fun endShare() {
        popup?.end()
        projection.also { projection = null }?.stop()
    }

    override fun quit() = stopSelf()
    override fun restart() = startActivity(Intent(this, MainActivity::class.java).setAction(MainActivity.SHARE_AGAIN).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    override fun changed() = startInForeground()

    override fun onDestroy() {
        running = false
        endShare()
        popup?.close()
        super.onDestroy()
    }

    private fun startInForeground(reading: Boolean = projection != null) {
        fun action(title: String, name: String) = Notification.Action.Builder(null, title,
            PendingIntent.getService(this, name.hashCode(), Intent(this, PopupService::class.java).setAction(name),
                PendingIntent.FLAG_IMMUTABLE)).build()
        val enabled = popup?.enabled != false
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Values Adopt Me")
            .setContentText(if (enabled) "Values activées" else "Values désactivées")
            .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            .setOngoing(true)
            .addAction(if (popup?.visible == true) action("Cacher", HIDE) else action("Afficher", SHOW))
            .addAction(action(if (enabled) "Désactiver" else "Activer", TOGGLE))
            .addAction(action("Arrêter", STOP))
            .build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, notification,
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE or if (reading) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION else 0)
        else if (Build.VERSION.SDK_INT >= 29 && reading) startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        else startForeground(1, notification)
    }

    companion object {
        /** Vrai tant que le pop-up tourne. */
        var running = false
            private set
        private const val CHANNEL = "popup"
        const val SHOW = "afficher"
        const val HIDE = "cacher"
        const val TOGGLE = "basculer"
        const val STOP = "arreter"
        const val CONSENT = "accord"
    }
}

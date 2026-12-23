package fr.shadeleo.petvalues.android

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.graphics.Point
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.provider.Settings
import android.view.*
import android.widget.LinearLayout
import android.widget.TextView
import fr.shadeleo.petvalues.*
import kotlin.math.abs

class PopupService : Service() {
    private val windows by lazy { getSystemService(WindowManager::class.java) }
    private val prefs by lazy { getSharedPreferences("popup", Context.MODE_PRIVATE) }
    private val main by lazy { Handler(mainLooper) }
    private var info = PopupInfo()
    @Volatile private var enabled = true
    private var values: Values? = null
    private var loading = false
    private var projection: MediaProjection? = null
    private var scanner: Scanner? = null
    private var labels: LabelView? = null
    private var expanded = false
    private var shown: View? = null

    private val params = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, // le jeu garde le clavier
        PixelFormat.TRANSLUCENT,
    ).apply { gravity = Gravity.TOP or Gravity.LEFT }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        enabled = prefs.getBoolean("enabled", true)
        params.x = prefs.getInt("x", dp(16))
        params.y = prefs.getInt("y", dp(96))
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Pop-up", NotificationManager.IMPORTANCE_LOW))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // L'accord du joueur pour lire l'écran ne sert qu'une fois : il est redemandé à chaque lancement.
        @Suppress("DEPRECATION") val consent = intent?.getParcelableExtra<Intent>(CONSENT)
        startInForeground(reading = consent != null || projection != null)
        if (consent != null && Settings.canDrawOverlays(this)) share(consent)
        if (!Settings.canDrawOverlays(this) || intent?.action == STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        when (intent?.action) {
            SHOW -> setVisible(true)
            HIDE -> setVisible(false)
            TOGGLE -> toggle()
            else -> setVisible(prefs.getBoolean("visible", true)) // relancé par Android
        }
        return START_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        shown?.post { moveInside() }
    }

    private fun share(consent: Intent) {
        endShare()
        val shared = getSystemService(MediaProjectionManager::class.java).getMediaProjection(Activity.RESULT_OK, consent) ?: return
        projection = shared
        shared.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { if (projection === shared) { endShare(); refresh(); startInForeground() } }
        }, main)
        val view = LabelView(this)
        // Android laisse passer les appuis vers le jeu si la fenêtre du dessus est transparente à 20 %.
        windows.addView(view, WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            alpha = 0.8f
            if (Build.VERSION.SDK_INT >= 28) layoutInDisplayCutoutMode =
                if (Build.VERSION.SDK_INT >= 30) WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS else WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        })
        labels = view
        val scan = Scanner(this, shared, ::screen, { enabled }) { reading -> main.post { if (labels === view) show(reading) } }
        scanner = scan
        scan.start()
        values?.let { scan.use(it.appraiser(info.system)) } ?: load()
    }

    private fun endShare() {
        scanner?.stop(); scanner = null
        labels?.let(windows::removeView); labels = null
        projection.also { projection = null }?.stop()
        info = info.copy(trade = null)
    }

    private fun load() {
        if (loading) return
        loading = true
        Thread {
            val loaded = Values.load(this)
            main.post {
                loading = false
                values = loaded
                info = info.copy(valuesNote = loaded?.let { "Values du " + java.text.DateFormat.getDateInstance(java.text.DateFormat.LONG, java.util.Locale.FRANCE).format(java.util.Date(it.database.fetchedAtMillis)) })
                loaded?.let { scanner?.use(it.appraiser(info.system)) }
                refresh()
            }
        }.start()
    }

    private fun show(reading: Reading?) {
        labels?.reading = reading
        if (info.trade != reading?.trade) { info = info.copy(trade = reading?.trade); refresh() }
    }

    /** Remet la bulle ou le panneau à jour sans le déplacer. */
    private fun refresh() { if (shown != null) display(expanded) }

    private fun change(system: ValueSystem) {
        info = info.copy(system = system)
        values?.let { scanner?.use(it.appraiser(system)) }
        refresh()
    }

    override fun onDestroy() {
        endShare()
        remove()
        super.onDestroy()
    }

    private fun toggle(expanded: Boolean = false) {
        enabled = !enabled
        prefs.edit().putBoolean("enabled", enabled).apply()
        if (shown != null) display(expanded)
        startInForeground()
    }

    private fun setVisible(visible: Boolean) {
        prefs.edit().putBoolean("visible", visible).apply()
        if (visible) display(expanded = false) else remove()
        startInForeground()
    }

    private fun remove() {
        shown?.let(windows::removeView)
        shown = null
    }

    private fun display(expanded: Boolean) {
        this.expanded = expanded
        remove()
        val view = if (expanded) panel() else bubble()
        windows.addView(view, params)
        shown = view
        view.post { if (shown === view) moveInside() }
    }

    private fun bubble(): View = label(16f, WHITE, bold = true).apply {
        gravity = Gravity.CENTER
        width = dp(64)
        height = dp(64)
        val verdict = info.trade?.verdict?.takeIf { enabled }
        text = when (verdict) { Verdict.WIN -> "▲"; Verdict.LOSE -> "▼"; Verdict.FAIR -> "="; Verdict.INCOMPLETE -> "?"; null -> if (enabled) "ON" else "OFF" }
        contentDescription = "Ouvrir le pop-up, values " + if (enabled) "activées" else "désactivées"
        background = shape(verdict?.let(::verdictColor) ?: if (enabled && projection != null) GOOD else MUTED, 32, 3, WHITE)
        setOnClickListener { display(expanded = true) }
        setOnTouchListener(Dragger())
    }

    private fun panel(): View = LinearLayout(this).apply {
        val texts = info.texts(enabled).let {
            when {
                projection == null -> it.copy(status = "En pause", totals = "Ouvre l'app et appuie sur Lancer")
                loading -> it.copy(status = "Chargement…", totals = "")
                values == null -> it.copy(status = "Pas de values", totals = "Ouvre l'app pour les ajouter")
                else -> it
            }
        }
        orientation = LinearLayout.VERTICAL
        background = shape(WHITE, 16, 1)
        setPadding(dp(16), dp(14), dp(16), dp(16))
        fun row(view: View, top: Int) = addView(view, LinearLayout.LayoutParams(dp(248), WindowManager.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(top) })
        fun text(value: String, size: Float, color: Int, bold: Boolean, top: Int) {
            if (value.isNotEmpty()) row(label(size, color, bold).apply { text = value }, top)
        }
        text("Values Adopt Me", 17f, INK, true, 0)
        text(texts.status, 20f, when (texts.verdict) {
            Verdict.WIN -> GOOD
            Verdict.LOSE -> BAD
            null -> MUTED
            else -> INK
        }, true, 10)
        text(texts.totals, 15f, INK, false, 4)
        text(texts.date, 14f, MUTED, false, 6)
        row(button { toggle(expanded = true) }.apply {
            style(if (enabled) "Désactiver" else "Activer", if (enabled) INK else GOOD, WHITE)
        }, 14)
        row(button { change(if (info.system == ValueSystem.SHARK) ValueSystem.FROST else ValueSystem.SHARK) }.apply {
            style(if (info.system == ValueSystem.SHARK) "Values Shark" else "Values Frost", if (info.system == ValueSystem.SHARK) 0xFF2F80D0.toInt() else 0xFF4FB3D9.toInt(), WHITE)
        }, 8)
        row(LinearLayout(context).apply {
            fun small(title: String, left: Int, action: () -> Unit) {
                val view: TextView = button(action).apply { style(title, SOFT, INK) }
                addView(view, LinearLayout.LayoutParams(0, WindowManager.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = dp(left) })
            }
            small("Réduire", 0) { display(expanded = false) }
            small("Cacher", 8) { setVisible(false) }
        }, 8)
        setOnTouchListener(Dragger())
    }

    private fun screen(): Point = if (Build.VERSION.SDK_INT >= 30) {
        windows.maximumWindowMetrics.bounds.let { Point(it.width(), it.height()) }
    } else {
        @Suppress("DEPRECATION") Point().also { windows.defaultDisplay.getRealSize(it) }
    }

    private fun moveInside() {
        val view = shown ?: return
        val screen = screen()
        params.x = params.x.coerceIn(0, maxOf(0, screen.x - view.width))
        params.y = params.y.coerceIn(0, maxOf(0, screen.y - view.height))
        windows.updateViewLayout(view, params)
    }

    /** Déplace la fenêtre ; un appui sans déplacement reste un clic. */
    private inner class Dragger : View.OnTouchListener {
        private val slop = ViewConfiguration.get(this@PopupService).scaledTouchSlop
        private var downX = 0f
        private var downY = 0f
        private var startX = 0
        private var startY = 0
        private var dragging = false

        override fun onTouch(view: View, event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX; downY = event.rawY
                    startX = params.x; startY = params.y
                    dragging = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY
                    if (abs(dx) > slop || abs(dy) > slop) dragging = true
                    if (dragging) {
                        params.x = startX + dx.toInt()
                        params.y = startY + dy.toInt()
                        moveInside()
                    }
                }
                MotionEvent.ACTION_UP -> if (dragging) {
                    prefs.edit().putInt("x", params.x).putInt("y", params.y).apply()
                } else if (view.hasOnClickListeners()) view.performClick()
            }
            return true
        }
    }

    private fun startInForeground(reading: Boolean = projection != null) {
        fun action(title: String, name: String) = Notification.Action.Builder(null, title,
            PendingIntent.getService(this, name.hashCode(), Intent(this, PopupService::class.java).setAction(name),
                PendingIntent.FLAG_IMMUTABLE)).build()
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Values Adopt Me")
            .setContentText(if (enabled) "Values activées" else "Values désactivées")
            .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            .setOngoing(true)
            .addAction(if (shown != null) action("Cacher", HIDE) else action("Afficher", SHOW))
            .addAction(action(if (enabled) "Désactiver" else "Activer", TOGGLE))
            .addAction(action("Arrêter", STOP))
            .build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, notification,
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE or if (reading) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION else 0)
        else if (Build.VERSION.SDK_INT >= 29 && reading) startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        else startForeground(1, notification)
    }

    companion object {
        private const val CHANNEL = "popup"
        const val SHOW = "afficher"
        const val HIDE = "cacher"
        const val TOGGLE = "basculer"
        const val STOP = "arreter"
        const val CONSENT = "accord"
    }
}

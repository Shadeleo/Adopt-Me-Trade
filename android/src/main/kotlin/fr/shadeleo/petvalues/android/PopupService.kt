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
import fr.shadeleo.petvalues.*
import kotlin.math.abs

class PopupService : Service() {
    private val windows by lazy { getSystemService(WindowManager::class.java) }
    private val prefs by lazy { getSharedPreferences("popup", Context.MODE_PRIVATE) }
    private val main by lazy { Handler(mainLooper) }
    private var state = PopupState()
    @Volatile private var enabled = true
    private var values: Values? = null
    private var loading = false
    private var projection: MediaProjection? = null
    private var scanner: Scanner? = null
    private var labels: LabelView? = null
    private var reading: Reading? = null
    private val memory = TradeMemory()
    private val searching = Searching()
    private val spot = BannerSpot()
    private val watch = TradeWatch()
    private val excel by lazy { ExcelFile(this) }
    private var picker: PetPicker? = null
    private var card: EditCard? = null
    private val bubble by lazy { PopupBubble(this) { display(expanded = true) }.apply { setOnTouchListener(Dragger()) } }
    private val panel by lazy { PopupPanel(this, ::press).apply { setOnTouchListener(Dragger()) } }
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
        running = true
        enabled = prefs.getBoolean("enabled", true)
        state = PopupState(enabled, if (prefs.getString("system", "") == "FROST") ValueSystem.FROST else ValueSystem.SHARK, prefs.getBoolean("banner", true))
        right = prefs.getBoolean("right", false)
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
        refresh()
        val scan = Scanner(this, shared, ::screen, { enabled }) { reading -> main.post { if (labels === view) show(reading) } }
        scanner = scan
        cover(shown != null)
        scan.start()
        values?.let { scan.use(it.appraiser(state.system)) } ?: load()
    }

    private fun endShare() {
        scanner?.stop(); scanner = null
        labels?.let(windows::removeView); labels = null
        projection.also { projection = null }?.stop()
        reading = null
        stopEditing()
    }

    private fun load() {
        if (loading) return
        loading = true
        refresh()
        Thread {
            val loaded = try { Values.ready(this) } catch (error: java.io.IOException) { android.util.Log.w("Values", "Values illisibles", error); null }
            main.post {
                loading = false
                values = loaded
                apply()
                if (loaded == null) say("Values illisibles") else fromExcel()
            }
        }.start()
    }

    /** Télécharge les dernières values. Les anciennes restent affichées en attendant. */
    private fun update() {
        if (state.reloading || loading) return
        fromExcel()
        state = state.copy(reloading = true)
        say("Mise à jour…", brief = false)
        val before = values
        Thread {
            val result = Values.update(this, before?.site)
            val fresh = if (result is Refreshed.Updated) try { Values.load(this) } catch (error: java.io.IOException) { android.util.Log.w("Values", "Values illisibles", error); null } else null
            if (result is Refreshed.Refused) android.util.Log.w("Values", "Mise à jour refusée : ${result.reason}")
            if (result is Refreshed.Offline) android.util.Log.w("Values", "Mise à jour impossible", result.error)
            main.post {
                state = state.copy(reloading = false)
                if (fresh != null) { values = fresh; apply() }
                say(if (result is Refreshed.Updated && fresh == null) "Values gardées" else result.said(values?.let { java.text.SimpleDateFormat("d MMMM", java.util.Locale.FRANCE).format(java.util.Date(it.site.fetchedAtMillis)) }.orEmpty()))
            }
        }.start()
    }

    /** Reprend les values fournies et celles du joueur. */
    private fun apply() {
        values?.let { scanner?.use(it.appraiser(state.system)) }
        refresh()
    }

    private var seen: Reading? = null
    private val again = Runnable { show(seen) }

    private fun show(raw: Reading?) {
        val now = android.os.SystemClock.elapsedRealtime()
        seen = raw
        val next = searching.update(raw, now)
        reading = next
        // L'écran peut ne plus bouger : la roue doit quand même finir par laisser la place à « ? ».
        main.removeCallbacks(again)
        if (next?.trade != null && next.labels.any { it.searching }) main.postDelayed(again, Searching.LONG + 50)
        val waiting = memory.update(next, now)
        val alert = watch.update(waiting ?: next, now)
        val summary = (waiting ?: next)?.summary(state.system)
        labels?.overlay = Overlay(next, waiting?.room(), summary.takeIf { state.banner && next != null }, alert, state.system,
            next?.takeIf { it.trade != null || waiting != null }?.let { spot.update(it, waiting) } ?: null.also { if (next == null && !memory.waiting) spot.reset() })
        state = state.copy(trade = summary.takeIf { next != null })
        refresh()
    }

    /** Un message court à la place du titre, effacé au bout de 4 secondes. */
    private fun say(text: String?, brief: Boolean = true) {
        main.removeCallbacks(quiet)
        state = state.copy(message = text)
        if (text != null && brief) main.postDelayed(quiet, 4_000)
        foldLater()
        refresh()
    }
    private val quiet = Runnable { state = state.copy(message = null); refresh() }

    /** Remet la bulle et le panneau à jour. */
    private fun refresh() {
        val message = state.message ?: if (projection == null) "En pause" else if (loading) "Chargement…" else null
        val now = state.copy(enabled = enabled && projection != null, message = message, trade = state.trade.takeIf { enabled })
        bubble.state = now
        panel.update(now)
    }

    /** Ouvert, le panneau cache des cases du jeu : il se replie seul dès qu'on ne s'en sert plus. */
    private val fold = Runnable { if (expanded && shown != null && !state.editing && !state.reloading) display(expanded = false) }
    private fun foldLater() {
        main.removeCallbacks(fold)
        if (expanded) main.postDelayed(fold, 6_000)
    }

    private fun press(key: PopupKey) { foldLater(); act(key) }

    private fun act(key: PopupKey): Unit = when (key) {
        PopupKey.TOGGLE -> if (projection == null) startActivity(Intent(this, MainActivity::class.java).setAction(MainActivity.PLAY).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) else toggle()
        PopupKey.COLLAPSE -> display(expanded = false)
        PopupKey.QUIT -> stopSelf()
        PopupKey.SYSTEM -> {
            state = state.copy(system = if (state.system == ValueSystem.SHARK) ValueSystem.FROST else ValueSystem.SHARK)
            prefs.edit().putString("system", state.system.name).apply()
            apply()
        }
        PopupKey.BANNER -> {
            state = state.copy(banner = !state.banner)
            prefs.edit().putBoolean("banner", state.banner).apply()
            show(seen)
        }
        PopupKey.RELOAD -> {
            update()
        }
        PopupKey.EDIT -> edit()
        PopupKey.DOWNLOAD -> download()
    }

    /** Reprend ce que le joueur a changé dans Excel. Vrai s'il y avait du nouveau. */
    private fun fromExcel(): Boolean {
        val now = values ?: return false
        try {
            val before = now.own.values
            val next = excel.edits(now.site, before) ?: return false
            now.own.replace(next)
            val count = (next.toSet() - before.toSet()).size.coerceAtLeast((before.toSet() - next.toSet()).size)
            apply()
            say("✓ $count changement${if (count > 1) "s" else ""} Excel")
        } catch (error: Exception) {
            android.util.Log.w("Values", "Excel", error)
            say("Excel illisible, rien changé")
        }
        return true
    }

    private fun download() {
        val now = values ?: return say("Chargement…")
        fromExcel() // des changements pas encore repris ne doivent pas être écrasés
        try {
            val place = excel.write(now.database)
            try { excel.open(place); say("Base ouverte") } catch (_: android.content.ActivityNotFoundException) { say("Dans Téléchargements") }
        } catch (error: Exception) {
            android.util.Log.w("Values", "Excel", error)
            say(if (Build.VERSION.SDK_INT < 29) "Android 10 minimum" else "Excel impossible")
        }
    }

    private fun stopEditing() {
        picker?.stop(); picker = null
        card?.close(); card = null
        if (state.editing) { state = state.copy(editing = false); say(null) }
    }

    private fun edit() {
        if (state.editing) return stopEditing()
        if (reading?.labels.isNullOrEmpty() || !enabled) return say("Ouvre ton sac")
        state = state.copy(editing = true)
        say("Touche un pet", brief = false)
        picker = PetPicker(this, windows, { reading }) { slot ->
            stopEditing()
            slot?.let(::correct)
        }.also { it.start() }
        // Le pop-up repasse au-dessus : on peut encore annuler avec le crayon.
        display(expanded)
    }

    private fun correct(shown: SlotValue) {
        val now = values ?: return
        val slot = shown.copy(print = scanner?.print(shown.box))
        val types = reading?.types
        val database = now.database
        card = EditCard(this, windows, slot, now.picture(slot.id) ?: scanner?.picture(slot.box), database, state.system,
            onReset = { database.forget(slot, now.pets, now.own); apply() },
            onSave = { database.correct(slot, it, types, now.pets, now.own); apply() }, onClose = { card = null; main.postDelayed({ if (card == null) scanner?.paused = false }, 600) })
        scanner?.paused = true
        card?.open()
    }

    override fun onDestroy() {
        running = false
        endShare()
        remove()
        super.onDestroy()
    }

    private fun toggle() {
        enabled = !enabled
        prefs.edit().putBoolean("enabled", enabled).apply()
        refresh()
        startInForeground()
    }

    private fun setVisible(visible: Boolean) {
        prefs.edit().putBoolean("visible", visible).apply()
        if (visible) display(expanded = false) else { remove(); cover(visible = false) }
        startInForeground()
    }

    private fun remove() {
        main.removeCallbacks(fold)
        shown?.let(windows::removeView)
        shown = null
    }

    /** Dit à la lecture où sont nos fenêtres. À appeler avant de les montrer ou de les déplacer. */
    private fun cover(visible: Boolean = true) {
        val popup = Box(params.x, params.y, dp(if (expanded) WIDE else BUBBLE), if (!expanded) dp(BUBBLE) else dp(TALL - if (state.trade == null) CARD else 0)).takeIf { visible }
        // Une fenêtre met un instant à s'effacer : son ancienne place reste ignorée un peu plus longtemps.
        val before = place
        place = popup
        scanner?.covers = listOfNotNull(popup, before)
        main.removeCallbacks(settled)
        main.postDelayed(settled, 500)
    }
    private var place: Box? = null
    private val settled = Runnable { scanner?.covers = listOfNotNull(place) }

    private fun display(expanded: Boolean) {
        this.expanded = expanded
        remove()
        foldLater()
        if (!expanded) params.x = edge()
        refresh()
        val view: View = if (expanded) panel else bubble
        cover()
        windows.addView(view, params)
        shown = view
        view.scaleX = 0.7f; view.scaleY = 0.7f; view.alpha = 0f
        view.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(180).start()
        view.post { if (shown === view) moveInside() }
    }

    private fun screen(): Point = if (Build.VERSION.SDK_INT >= 30) {
        windows.maximumWindowMetrics.bounds.let { Point(it.width(), it.height()) }
    } else {
        @Suppress("DEPRECATION") Point().also { windows.defaultDisplay.getRealSize(it) }
    }

    /** La bulle se range contre un bord : elle ne cache ainsi ni le sac ni le trade. */
    private var right = false
    private fun edge() = if (right) maxOf(0, screen().x - dp(BUBBLE)) else 0

    private fun moveInside(dragging: Boolean = false) {
        val view = shown ?: return
        val screen = screen()
        params.x = if (!expanded && !dragging) edge() else params.x.coerceIn(0, maxOf(0, screen.x - view.width))
        params.y = params.y.coerceIn(0, maxOf(0, screen.y - view.height))
        cover()
        windows.updateViewLayout(view, params)
    }

    /** Lâchée au milieu, la bulle glisse jusqu'au bord. */
    private fun slide() {
        val view = shown ?: return
        android.animation.ValueAnimator.ofInt(params.x, edge()).setDuration(160).apply {
            interpolator = android.view.animation.DecelerateInterpolator()
            addUpdateListener { if (shown === view && !expanded) { params.x = it.animatedValue as Int; moveInside(dragging = true) } }
        }.start()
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
                        moveInside(dragging = true)
                    }
                }
                MotionEvent.ACTION_UP -> if (dragging) {
                    right = params.x + view.width / 2 > screen().x / 2
                    prefs.edit().putBoolean("right", right).putInt("y", params.y).apply()
                    if (expanded) foldLater() else slide()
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

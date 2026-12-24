package fr.shadeleo.petvalues.android

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Point
import android.os.Build
import android.os.Handler
import android.os.SystemClock
import android.view.*
import fr.shadeleo.petvalues.*
import kotlin.math.abs

/**
 * Tout ce qui est posé sur le jeu : la bulle, le panneau, les étiquettes et le bandeau.
 * [type] : sorte de fenêtre autorisée. Posées par le service d'accessibilité, elles laissent passer les appuis même opaques.
 */
class Popup(private val context: Context, private val type: Int, private val host: Host) {
    interface Host {
        /** Le joueur ferme le pop-up. */
        fun quit()
        /** Le joueur veut relancer une lecture arrêtée. */
        fun restart()
        /** L'état a changé : la notification, s'il y en a une, doit suivre. */
        fun changed()
    }

    private val trusted = type == WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
    private val windows by lazy { context.getSystemService(WindowManager::class.java) }
    private val prefs by lazy { context.getSharedPreferences("popup", Context.MODE_PRIVATE) }
    private val main by lazy { Handler(context.mainLooper) }
    private var state = PopupState()
    @Volatile var enabled = true; private set
    private var values: Values? = null
    private var loading = false
    private var scanner: Scanner? = null
    private var labels: LabelView? = null
    private var read: Reading? = null
    private val memory = TradeMemory()
    private val searching = Searching()
    private val spot = BannerSpot()
    private val watch = TradeWatch()
    private val excel by lazy { ExcelFile(context) }
    private var picker: PetPicker? = null
    private var card: EditCard? = null
    private val bubble by lazy { PopupBubble(context) { display(expanded = true) }.apply { setOnTouchListener(Dragger()) } }
    private val panel by lazy { PopupPanel(context, ::press).apply { setOnTouchListener(Dragger()) } }
    private var expanded = false
    private var shown: View? = null

    private val params = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
        type,
        // Le jeu garde le clavier. Un appui à côté est signalé, sans dire où : le sac va peut-être défiler.
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
        PixelFormat.TRANSLUCENT,
    ).apply { gravity = Gravity.TOP or Gravity.LEFT }

    init {
        enabled = prefs.getBoolean("enabled", true)
        state = PopupState(enabled, if (prefs.getString("system", "") == "FROST") ValueSystem.FROST else ValueSystem.SHARK, prefs.getBoolean("banner", true))
        params.y = prefs.getInt("y", context.dp(96))
    }

    val visible get() = shown != null

    /** L'écran a tourné ou changé de taille. */
    fun turned() { shown?.post { moveInside() } }

    /** Commence à lire le jeu avec [eye]. */
    fun begin(eye: Eye) {
        end()
        val view = LabelView(context)
        // Android laisse passer les appuis vers le jeu si la fenêtre du dessus est transparente à 20 %.
        windows.addView(view, WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT, type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            if (!trusted) alpha = 0.8f
            if (Build.VERSION.SDK_INT >= 28) layoutInDisplayCutoutMode =
                if (Build.VERSION.SDK_INT >= 30) WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS else WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        })
        labels = view
        refresh()
        val scan = Scanner(eye, { enabled }) { reading, still -> main.post { if (labels === view) { show(reading); view.settle(still) } } }
        scanner = scan
        cover(shown != null)
        scan.start()
        values?.let { scan.use(it.appraiser(state.system)) } ?: load()
    }

    fun end() {
        scanner?.stop(); scanner = null
        labels?.let(windows::removeView); labels = null
        read = null; seen = null
        spot.reset()
        state = state.copy(trade = null)
        stopEditing()
        refresh()
    }

    private fun load() {
        if (loading) return
        loading = true
        refresh()
        Thread {
            val loaded = try { Values.ready(context) } catch (error: java.io.IOException) { android.util.Log.w("Values", "Values illisibles", error); null }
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
            val result = Values.update(context, before?.site)
            val fresh = if (result is Refreshed.Updated) try { Values.load(context) } catch (error: java.io.IOException) { android.util.Log.w("Values", "Values illisibles", error); null } else null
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
        val now = SystemClock.elapsedRealtime()
        seen = raw
        val next = searching.update(raw, now)
        read = next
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
        val message = state.message ?: if (scanner == null) "En pause" else if (loading) "Chargement…" else null
        val now = state.copy(enabled = enabled && scanner != null, message = message, trade = state.trade.takeIf { enabled })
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
        PopupKey.TOGGLE -> if (scanner == null) host.restart() else toggle()
        PopupKey.COLLAPSE -> display(expanded = false)
        PopupKey.QUIT -> host.quit()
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
        if (read?.labels.isNullOrEmpty() || !enabled) return say("Ouvre ton sac")
        state = state.copy(editing = true)
        say("Touche un pet", brief = false)
        picker = PetPicker(context, windows, type, { read }) { slot ->
            stopEditing()
            slot?.let(::correct)
        }.also { it.start() }
        // Le pop-up repasse au-dessus : on peut encore annuler avec le crayon.
        display(expanded)
    }

    private fun correct(shown: SlotValue) {
        val now = values ?: return
        val slot = shown.copy(print = scanner?.print(shown.box))
        val types = read?.types
        val database = now.database
        card = EditCard(context, windows, type, slot, now.picture(slot.id) ?: scanner?.picture(slot.box), database, state.system,
            onReset = { database.forget(slot, now.pets, now.own); apply() },
            onSave = { database.correct(slot, it, types, now.pets, now.own); apply() }, onClose = { card = null; main.postDelayed({ if (card == null) scanner?.paused = false }, 600) })
        scanner?.paused = true
        card?.open()
    }

    /** Tout enlever de l'écran. */
    fun close() {
        end()
        remove()
        main.removeCallbacksAndMessages(null)
    }

    fun toggle() {
        enabled = !enabled
        prefs.edit().putBoolean("enabled", enabled).apply()
        refresh()
        host.changed()
    }

    fun setVisible(visible: Boolean) {
        prefs.edit().putBoolean("visible", visible).apply()
        if (visible) display(expanded = false) else { remove(); cover(visible = false) }
        host.changed()
    }

    private fun remove() {
        main.removeCallbacks(fold)
        shown?.let(windows::removeView)
        shown = null
    }

    /** Dit à la lecture où sont nos fenêtres. À appeler avant de les montrer ou de les déplacer. */
    private fun cover(visible: Boolean = true) {
        val popup = Box(params.x + notch(), params.y, dp(if (expanded) WIDE else BUBBLE), if (!expanded) dp(BUBBLE) else dp(TALL - if (state.trade == null) CARD else 0)).takeIf { visible }
        // Une fenêtre met un instant à s'effacer : son ancienne place reste ignorée un peu plus longtemps.
        val before = place
        place = popup
        scanner?.covers = listOfNotNull(popup, before)
        main.removeCallbacks(settled)
        main.postDelayed(settled, 500)
    }
    /** Android pose nos fenêtres à côté du trou de la caméra, pas dessous : tout est décalé d'autant. */
    private fun notch() = if (Build.VERSION.SDK_INT >= 30) windows.maximumWindowMetrics.windowInsets.displayCutout?.safeInsetLeft ?: 0 else 0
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

    fun screen(): Point = if (Build.VERSION.SDK_INT >= 30) {
        windows.maximumWindowMetrics.bounds.let { Point(it.width(), it.height()) }
    } else {
        @Suppress("DEPRECATION") Point().also { windows.defaultDisplay.getRealSize(it) }
    }

    /** La bulle se range contre un bord : elle ne cache ainsi ni le sac ni le trade. */
    private var right = prefs.getBoolean("right", false)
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
        private val slop = ViewConfiguration.get(context).scaledTouchSlop
        private var downX = 0f
        private var downY = 0f
        private var startX = 0
        private var startY = 0
        private var dragging = false

        override fun onTouch(view: View, event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_OUTSIDE -> { outside(); return true }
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

    /** Appui dans le jeu : les étiquettes du sac se cachent le temps de savoir s'il défile, et le panneau se range. */
    private fun outside() {
        if (trusted && read?.let { it.trade == null } == true && !state.editing) { scanner?.touched(); labels?.settle(false) }
        if (expanded && !state.editing && !state.reloading) display(expanded = false)
    }

    private fun dp(value: Int) = context.dp(value)
}

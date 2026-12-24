package fr.shadeleo.petvalues.android

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import fr.shadeleo.petvalues.*

class MainActivity : Activity() {
    private lateinit var help: TextView
    private lateinit var main: TextButton
    private lateinit var unlock: TextButton
    private lateinit var other: TextButton
    private lateinit var stop: TextButton

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.decorView.systemUiVisibility = 0 // icônes claires sur l'en-tête bleu
        help = TextView(this).apply {
            typeface = gameFont()
            textSize = 19f
            setTextColor(Skin.Ink)
            setLineSpacing(0f, 1.15f)
            setPadding(dp(20), dp(18), dp(20), dp(18))
            background = GradientDrawable().apply { setColor(Skin.White); cornerRadius = dp(18).toFloat(); setStroke(dp(3), Skin.Frame) }
        }
        main = TextButton(this, Skin.Green) { onMain() }
        unlock = TextButton(this, Skin.Orange) { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) }.apply { text = "Débloquer l'activation" }
        other = TextButton(this, Skin.Grey) { startSharing() }.apply { text = "Partage d'écran" }
        stop = TextButton(this, Skin.Red) { stopService(Intent(this, PopupService::class.java)); stop.visibility = View.GONE }.apply { text = "Arrêter" }
        // Téléphone couché : le texte à gauche, les boutons à côté, visibles sans faire défiler.
        val wide = resources.configuration.run { orientation == Configuration.ORIENTATION_LANDSCAPE && screenHeightDp < 600 }
        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fun row(view: View, top: Int, height: Int) = addView(view, LinearLayout.LayoutParams(MATCH_PARENT, dp(height)).apply { topMargin = dp(top) })
            row(main, 0, 64); row(unlock, 12, 56); row(other, 12, 56); row(stop, 12, 56)
        }
        val column = LinearLayout(this).apply {
            orientation = if (wide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            setPadding(dp(20), dp(if (wide) 16 else 24), dp(20), dp(20))
            if (wide) {
                addView(help, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1.6f))
                addView(buttons, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { leftMargin = dp(20) })
            } else {
                addView(help, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
                addView(buttons, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(22) })
            }
        }
        // Largeur limitée pour rester lisible sur tablette.
        val width = if (wide) MATCH_PARENT else minOf(resources.displayMetrics.widthPixels, dp(520))
        val header = object : View(this) {
            override fun onDraw(canvas: Canvas) = pen(canvas) {
                val density = resources.displayMetrics.density.toDouble()
                val w = this@MainActivity.window.decorView.width / density; val h = height / density
                round(0.0, 0.0, w, h, 0.0, Skin.Frame)
                for (i in 0..(w / 26).toInt()) round(i * 26.0, h - if (i % 2 == 0) 54 else 24, 9.0, 9.0, 9.0, 0x28FFFFFF)
                round(0.0, h - 4, w, 4.0, 0.0, Skin.Deep)
                val left = w / 2 - 112
                icon(Icon.PAW, left, h - 52, 32.0, Skin.White)
                sticker("Values Adopt Me", left + 42, h - 26, 29.0, Skin.White, Skin.Deep, 0, w - left - 50)
            }
        }
        val scroll = ScrollView(this).apply { addView(FrameLayout(context).apply { addView(column, FrameLayout.LayoutParams(width, WRAP_CONTENT, Gravity.CENTER_HORIZONTAL)) }) }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Skin.Sky)
            addView(header, LinearLayout.LayoutParams(MATCH_PARENT, dp(76)))
            // L'en-tête passe derrière la barre d'état.
            setOnApplyWindowInsetsListener { _, insets ->
                @Suppress("DEPRECATION") val top = insets.systemWindowInsetTop
                @Suppress("DEPRECATION") val bottom = insets.systemWindowInsetBottom
                @Suppress("DEPRECATION") val sides = insets.systemWindowInsetLeft to insets.systemWindowInsetRight
                header.layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, dp(76) + top)
                scroll.setPadding(sides.first, 0, sides.second, 0) // la caméra ou les boutons d'Android, sur le côté
                setPadding(0, 0, 0, bottom)
                insets
            }
            addView(scroll, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        })
    }

    /** Lire le jeu sans partage d'écran demande Android 11. */
    private val direct = Build.VERSION.SDK_INT >= 30

    override fun onResume() {
        super.onResume()
        val ready = direct && ReaderService.allowed(this)
        val drawing = Settings.canDrawOverlays(this)
        val open = if (roblox() != null) "Roblox s'ouvre tout seul" else "Ouvre ensuite Roblox"
        help.text = when {
            ready -> "C'est prêt ! Ouvre Roblox quand tu veux, ici ou depuis ton écran d'accueil : les values s'affichent toutes seules sur tes pets et tes trades.\n\nTu peux faire un live en même temps : l'app n'utilise pas le partage d'écran."
            direct && !tried -> "Une seule activation, et c'est fini :\n\n1.  Appuie sur Activer.\n2.  Ouvre « Applications installées » ou « Services téléchargés ».\n3.  Choisis Values Adopt Me et active l'option.\n\nÀ quoi ça sert ? Quand Roblox est ouvert, l'app regarde l'image du jeu pour trouver tes pets. Rien n'est capturé ailleurs, rien n'est enregistré ni envoyé, et elle n'appuie jamais à ta place."
            direct -> "Pas encore activé.\n\nAndroid affiche « Paramètre restreint » ? C'est sa protection pour les apps installées hors du Play Store. Si tu fais confiance à cette app :\n\n1.  Appuie sur Débloquer l'activation.\n2.  En haut à droite, touche  ⋮  puis « Autoriser les paramètres restreints ».\n3.  Reviens ici et appuie sur Activer.\n\nCela ne débloque que Values Adopt Me."
            drawing -> "Appuie sur Jouer et accepte le partage de l'écran. $open, et les values s'affichent sur tes pets.\n\nL'écran est lu sur ton appareil : rien n'est enregistré ni envoyé."
            else -> "Une seule fois : autorise l'app à s'afficher au-dessus du jeu. Choisis Values Adopt Me, active l'option, puis reviens ici."
        }
        main.text = if (ready || !direct && drawing) "Jouer" else if (direct) "Activer" else "Autoriser"
        fun View.show(yes: Boolean) { visibility = if (yes) View.VISIBLE else View.GONE }
        unlock.show(direct && !ready && tried && Build.VERSION.SDK_INT >= 33)
        // Le partage d'écran reste possible si l'activation est refusée par le téléphone.
        other.show(direct && !ready && tried && !PopupService.running)
        stop.show(PopupService.running)
        if (ready && PopupService.running) { stopService(Intent(this, PopupService::class.java)); stop.show(false) } // un seul pop-up à la fois
        if (!ready && !PopupService.running) Values.prepare(this)
        // De retour après l'autorisation, ou appelée par le pop-up en pause : on enchaîne sans autre appui.
        if (drawing && (asked || intent.action == SHARE_AGAIN)) {
            asked = false
            intent.action = Intent.ACTION_MAIN
            startSharing()
        }
    }

    /** Le joueur a déjà ouvert les réglages sans que l'activation aboutisse. */
    private var tried
        get() = getSharedPreferences("popup", MODE_PRIVATE).getBoolean("tried", false)
        set(value) = getSharedPreferences("popup", MODE_PRIVATE).edit().putBoolean("tried", value).apply()

    private fun onMain() {
        if (!direct) return startSharing()
        if (!ReaderService.allowed(this)) {
            tried = true
            // Certains téléphones placent directement la liste sur l'app.
            val me = android.content.ComponentName(this, ReaderService::class.java).flattenToString()
            return startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).putExtra(":settings:fragment_args_key", me)
                .putExtra(":settings:show_fragment_args", Bundle().apply { putString(":settings:fragment_args_key", me) }))
        }
        ReaderService.reopen()
        roblox()?.let(::startActivity) ?: run { help.text = "Roblox n'est pas installé sur cet appareil. Installe-le, puis ouvre-le : les values s'afficheront toutes seules." }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent) }

    private var asked = false
    private fun roblox() = packageManager.getLaunchIntentForPackage("com.roblox.client")

    private fun startSharing() {
        if (!Settings.canDrawOverlays(this)) {
            asked = true
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return
        }
        // La notification permet de retrouver le pop-up une fois caché.
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), NOTIFY)
        } else share()
    }

    /** Oui ou non, la suite est la même : la notification n'est qu'un raccourci. */
    override fun onRequestPermissionsResult(request: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(request, permissions, results)
        if (request == NOTIFY && permissions.isNotEmpty()) share()
    }

    private fun share() {
        val manager = getSystemService(MediaProjectionManager::class.java)
        startActivityForResult(if (Build.VERSION.SDK_INT >= 34) manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay()) else manager.createScreenCaptureIntent(), SHARE)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        super.onActivityResult(request, result, data)
        if (result != RESULT_OK || data == null) return
        if (request == SHARE) {
            startForegroundService(Intent(this, PopupService::class.java).setAction(PopupService.SHOW).putExtra(PopupService.CONSENT, data))
            roblox()?.let(::startActivity)
        }
    }

    companion object {
        private const val NOTIFY = 1
        private const val SHARE = 2
        /** Relance la lecture tout de suite, sans passer par le bouton. */
        const val SHARE_AGAIN = "jouer"
    }
}

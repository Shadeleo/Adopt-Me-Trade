package fr.shadeleo.petvalues.android

import android.app.Activity
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.drawable.GradientDrawable
import android.net.Uri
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
    private lateinit var mode: TextButton

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.decorView.systemUiVisibility = 0 // icônes claires sur l'en-tête bleu
        window.decorView.filterTouchesWhenObscured = true // aucune autre app ne peut faire appuyer ici en se posant par-dessus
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
        mode = TextButton(this, Skin.Blue) {
            Share.want(this, !Share.wanted(this))
            if (Share.wanted(this)) ReaderService.reopen(asked = false) else Share.stop(this)
            say()
        }
        // Téléphone couché : le texte à gauche, les boutons à côté, visibles sans faire défiler.
        val wide = resources.configuration.run { orientation == Configuration.ORIENTATION_LANDSCAPE && screenHeightDp < 600 }
        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fun row(view: View, top: Int, height: Int) = addView(view, LinearLayout.LayoutParams(MATCH_PARENT, dp(height)).apply { topMargin = dp(top) })
            row(main, 0, 64); row(unlock, 12, 56); row(mode, 12, 56)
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

    override fun onResume() { super.onResume(); say() }

    private fun say() {
        val ready = ReaderService.allowed(this)
        help.text = when {
            ready && Share.wanted(this) -> "C'est prêt ! Ouvre Roblox, ici ou depuis ton écran d'accueil.\n\nMode fluide : les values suivent ton sac quand tu le fais défiler. À chaque partie, Android demande de partager l'écran : accepte. L'app ne regarde que Roblox, et rien ne quitte ton appareil.\n\nTu fais un live ? Passe en mode live."
            ready -> "C'est prêt ! Ouvre Roblox, ici ou depuis ton écran d'accueil.\n\nMode live : aucun partage d'écran, donc ton live peut tourner en même temps. Les values se cachent pendant que ton sac défile, puis reviennent.\n\nPas de live ? Le mode fluide est bien plus agréable."
            !tried -> "Une seule activation, et c'est fini :\n\n1.  Appuie sur Activer.\n2.  Ouvre « Applications installées » ou « Services téléchargés ».\n3.  Choisis Values Adopt Me et active l'option.\n\nÀ quoi ça sert ? Quand Roblox est ouvert, l'app regarde l'image du jeu pour trouver tes pets. Rien n'est capturé ailleurs, rien n'est enregistré ni envoyé, et elle n'appuie jamais à ta place."
            else -> "Pas encore activé.\n\nAndroid affiche « Paramètre restreint » ? C'est sa protection pour les apps installées hors du Play Store. Si tu fais confiance à cette app :\n\n1.  Appuie sur Débloquer l'activation.\n2.  En haut à droite, touche  ⋮  puis « Autoriser les paramètres restreints ».\n3.  Reviens ici et appuie sur Activer.\n\nCela ne débloque que Values Adopt Me."
        }
        main.text = if (ready) "Jouer" else "Activer"
        fun View.show(yes: Boolean) { visibility = if (yes) View.VISIBLE else View.GONE }
        mode.show(ready)
        mode.text = if (Share.wanted(this)) "Passer en mode live" else "Passer en mode fluide"
        unlock.show(!ready && tried && Build.VERSION.SDK_INT >= 33)
        if (!ready) Values.prepare(this)
    }

    /** Le joueur a déjà ouvert les réglages sans que l'activation aboutisse. */
    private var tried
        get() = getSharedPreferences("popup", MODE_PRIVATE).getBoolean("tried", false)
        set(value) = getSharedPreferences("popup", MODE_PRIVATE).edit().putBoolean("tried", value).apply()

    private fun onMain() {
        if (!ReaderService.allowed(this)) {
            tried = true
            // Certains téléphones placent directement la liste sur l'app.
            val me = android.content.ComponentName(this, ReaderService::class.java).flattenToString()
            return startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).putExtra(":settings:fragment_args_key", me)
                .putExtra(":settings:show_fragment_args", Bundle().apply { putString(":settings:fragment_args_key", me) }))
        }
        val game = ShareActivity.game(this)
        val ask = game != null && Share.wanted(this) && Share.now == null
        ReaderService.reopen(ask)
        if (ask) return startActivity(Intent(this, ShareActivity::class.java).putExtra(ShareActivity.PLAY, true))
        game?.let(::startActivity) ?: run { help.text = "Roblox n'est pas installé sur cet appareil. Installe-le, puis ouvre-le : les values s'afficheront toutes seules." }
    }
}

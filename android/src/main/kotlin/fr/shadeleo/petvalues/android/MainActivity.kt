package fr.shadeleo.petvalues.android

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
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
        stop = TextButton(this, Skin.Red) { stopService(Intent(this, PopupService::class.java)); stop.visibility = View.GONE }.apply { text = "Arrêter" }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(24), dp(20), dp(24))
            fun row(view: View, top: Int, height: Int) = addView(view, LinearLayout.LayoutParams(MATCH_PARENT, height).apply { topMargin = dp(top) })
            row(help, 0, WRAP_CONTENT)
            row(main, 22, dp(64))
            row(stop, 12, dp(56))
        }
        // Largeur limitée pour rester lisible sur tablette.
        val width = minOf(resources.displayMetrics.widthPixels, dp(520))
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
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Skin.Sky)
            addView(header, LinearLayout.LayoutParams(MATCH_PARENT, dp(76)))
            // L'en-tête passe derrière la barre d'état.
            setOnApplyWindowInsetsListener { _, insets ->
                @Suppress("DEPRECATION") val top = insets.systemWindowInsetTop
                @Suppress("DEPRECATION") val bottom = insets.systemWindowInsetBottom
                header.layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, dp(76) + top)
                setPadding(0, 0, 0, bottom)
                insets
            }
            addView(ScrollView(context).apply {
                addView(FrameLayout(context).apply { addView(column, FrameLayout.LayoutParams(width, WRAP_CONTENT, Gravity.CENTER_HORIZONTAL)) })
            }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        })
    }

    override fun onResume() {
        super.onResume()
        val allowed = Settings.canDrawOverlays(this)
        help.text = if (allowed) {
            "Appuie sur Jouer et accepte le partage de l'écran. ${if (roblox() != null) "Roblox s'ouvre tout seul" else "Ouvre ensuite Roblox"}, et les values s'affichent sur tes pets.\n\nL'écran est lu sur ton appareil : rien n'est enregistré ni envoyé."
        } else {
            "Une seule fois : autorise l'app à s'afficher au-dessus du jeu. Choisis Values Adopt Me, active l'option, puis reviens ici."
        }
        main.text = if (allowed) "Jouer" else "Autoriser"
        stop.visibility = if (PopupService.running) View.VISIBLE else View.GONE
        if (!PopupService.running) Values.prepare(this)
        // De retour après l'autorisation, ou appelée par le pop-up en pause : on enchaîne sans autre appui.
        if (allowed && (asked || intent.action == PLAY)) {
            asked = false
            intent.action = Intent.ACTION_MAIN
            onMain()
        }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent) }

    private var asked = false
    private fun roblox() = packageManager.getLaunchIntentForPackage("com.roblox.client")

    private fun onMain() {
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
        const val PLAY = "jouer"
    }
}

package fr.shadeleo.petvalues.android

import android.Manifest
import android.app.Activity
import android.content.Intent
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

class MainActivity : Activity() {
    private lateinit var help: TextView
    private lateinit var main: TextView
    private lateinit var stop: TextView
    private lateinit var add: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
        help = label(17f, INK).apply { setLineSpacing(0f, 1.25f) }
        main = button { onMain() }
        stop = button { stopService(Intent(this, PopupService::class.java)) }.apply { style("Arrêter", SOFT, INK) }
        add = button {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), IMPORT)
        }.apply { style("Ajouter mes values", SOFT, INK) }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(32), dp(24), dp(24))
            fun row(view: View, top: Int) = addView(view, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(top) })
            row(label(28f, INK, bold = true).apply { text = "Values Adopt Me" }, 0)
            row(help, 12)
            row(main, 28)
            row(stop, 12)
            row(add, 12)
        }
        // Largeur limitée pour rester lisible sur tablette.
        val width = minOf(resources.displayMetrics.widthPixels, dp(520))
        setContentView(ScrollView(this).apply {
            fitsSystemWindows = true
            setBackgroundColor(WHITE)
            addView(FrameLayout(context).apply {
                addView(column, FrameLayout.LayoutParams(width, WRAP_CONTENT, Gravity.CENTER_HORIZONTAL))
            })
        })
    }

    override fun onResume() {
        super.onResume()
        val allowed = Settings.canDrawOverlays(this)
        help.text = if (allowed && !Values.present(this)) {
            "Il manque les values. Appuie sur « Ajouter mes values » et choisis ton fichier .zip (pet.bd et images-pets)."
        } else if (allowed) {
            "Tout est prêt. Appuie sur Lancer, accepte le partage de tout l'écran, puis ouvre Roblox. Les values se posent toutes seules sur ton sac et tes trades. L'écran est lu sur ton appareil : rien n'est enregistré ni envoyé."
        } else {
            "Pour s'afficher au-dessus du jeu, l'app a besoin de ton autorisation. Appuie sur le bouton, choisis Values Adopt Me, puis active l'option."
        }
        main.style(if (allowed) "Lancer" else "Autoriser l'affichage", GOOD, WHITE)
        stop.visibility = if (allowed) View.VISIBLE else View.GONE
    }

    private fun onMain() {
        if (!Settings.canDrawOverlays(this)) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return
        }
        // La notification permet de retrouver le pop-up une fois caché.
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        val manager = getSystemService(MediaProjectionManager::class.java)
        startActivityForResult(if (Build.VERSION.SDK_INT >= 34) manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay()) else manager.createScreenCaptureIntent(), SHARE)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        super.onActivityResult(request, result, data)
        if (result != RESULT_OK || data == null) return
        if (request == SHARE) {
            startForegroundService(Intent(this, PopupService::class.java).setAction(PopupService.SHOW).putExtra(PopupService.CONSENT, data))
        } else if (request == IMPORT) {
            val file = data.data ?: return
            add.style("Un instant…", SOFT, INK)
            Thread {
                val problem = try { Values.import(applicationContext, file); null } catch (error: java.io.IOException) { error.message ?: "fichier illisible" }
                runOnUiThread {
                    add.style("Ajouter mes values", SOFT, INK)
                    android.widget.Toast.makeText(this, problem?.let { "Impossible : $it" } ?: "Values ajoutées. Appuie sur Lancer.", android.widget.Toast.LENGTH_LONG).show()
                    onResume()
                }
            }.start()
        }
    }

    private companion object { const val SHARE = 2; const val IMPORT = 3 }
}

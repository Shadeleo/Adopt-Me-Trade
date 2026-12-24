package fr.shadeleo.petvalues.android

import android.app.Activity
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Bundle
import android.view.WindowInsets
import android.widget.ImageView
import java.io.File

/** Affiche en plein écran une image du dossier de l'app : adb shell am start -n … --es image sac.png */
class SampleActivity : Activity() {
    private lateinit var view: ImageView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = ReaderService.TEST
        view = ImageView(this).apply {
            setBackgroundColor(Color.rgb(90, 140, 190))
            setOnClickListener { android.util.Log.i("Sample", "appui reçu par le jeu") }
        }
        setContentView(view)
        if (android.os.Build.VERSION.SDK_INT >= 30) window.insetsController?.hide(WindowInsets.Type.systemBars())
        show(intent)
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); show(intent) }

    private fun show(intent: Intent): Unit = view.setImageBitmap(BitmapFactory.decodeFile(File(getExternalFilesDir(null), intent.getStringExtra("image") ?: return).path))
}

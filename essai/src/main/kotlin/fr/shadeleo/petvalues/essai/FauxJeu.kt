package fr.shadeleo.petvalues.essai

import android.app.Activity
import android.content.Intent
import android.graphics.*
import android.os.Bundle
import android.view.*
import java.io.File
import kotlin.concurrent.thread

/**
 * Se fait passer pour le jeu : une image dessinée en continu sur une surface, comme un vrai jeu.
 * adb shell am start -n … --es image sac.png [--ei bord 90] [--ef taille 0.6] [--ei defile 12]
 * ouvre : la fenêtre grandit en s'ouvrant ; defile : le contenu du sac défile par moments.
 * bord : place laissée à la caméra ; taille : le jeu dessine plus petit et Android agrandit.
 */
class FauxJeu : Activity(), SurfaceHolder.Callback {
    @Volatile private var picture: Bitmap? = null
    @Volatile private var speed = 0
    /** Un sac de seize lignes, dans les mesures de ph-sac.png. */
    @Volatile private var strip: Bitmap? = null
    /** Un doigt qui lance le sac : départ vif, puis il ralentit et s'arrête, une fois vers le bas, une fois vers le haut. */
    @Volatile private var flick = 0f
    @Volatile private var opens = false
    @Volatile private var shownAt = 0L
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    @Volatile private var running = false
    private lateinit var view: SurfaceView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        view = SurfaceView(this).apply { holder.addCallback(this@FauxJeu); setOnClickListener { android.util.Log.i("Sample", "appui reçu par le jeu") } }
        setContentView(view)
        if (android.os.Build.VERSION.SDK_INT >= 30) window.insetsController?.hide(WindowInsets.Type.systemBars())
        show(intent)
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); show(intent) }

    private fun show(intent: Intent) {
        picture = BitmapFactory.decodeFile(File(getExternalFilesDir(null), intent.getStringExtra("image") ?: return).path)
        strip = intent.getStringExtra("bande")?.let { BitmapFactory.decodeFile(File(getExternalFilesDir(null), it).path) }
        speed = intent.getIntExtra("defile", 0); flick = intent.getFloatExtra("lance", 0f); opens = intent.getBooleanExtra("ouvre", false); shownAt = android.os.SystemClock.uptimeMillis()
        val edge = intent.getIntExtra("bord", 0); val size = intent.getFloatExtra("taille", 1f)
        val all = if (android.os.Build.VERSION.SDK_INT >= 30) windowManager.maximumWindowMetrics.bounds else return
        val w = maxOf(all.width(), all.height()) - edge; val h = minOf(all.width(), all.height())
        window.attributes = window.attributes.apply { width = if (edge > 0) w else -1; height = if (edge > 0) h else -1; gravity = Gravity.END or Gravity.TOP }
        if (size < 1) view.holder.setFixedSize((w * size).toInt(), (h * size).toInt()) else view.holder.setSizeFromLayout()
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        running = true
        thread {
            var at = 0
            while (running) {
                val canvas = try { holder.lockHardwareCanvas() } catch (_: IllegalStateException) { null } ?: continue
                try {
                    canvas.drawColor(Color.rgb(90, 140, 190))
                    picture?.let {
                        val now = android.os.SystemClock.uptimeMillis() - shownAt
                        // Une fenêtre du jeu s'ouvre en grandissant.
                        val grow = if (opens) (0.6f + 0.4f * now / 700f).coerceAtMost(1f) else 1f
                        val scale = minOf(canvas.width / it.width.toFloat(), canvas.height / it.height.toFloat()) * grow
                        canvas.translate((canvas.width - it.width * scale) / 2, (canvas.height - it.height * scale) / 2)
                        canvas.scale(scale, scale); canvas.drawBitmap(it, 0f, 0f, paint)
                        if (speed > 0 || flick > 0) {
                            // Le contenu du sac défile une seconde, puis se repose deux secondes.
                            if (now % 3000 < 1000) at += speed
                            if (flick > 0) {
                                val part = now % 3000 / 3000f
                                val way = if (part < 0.6f) 1 - Math.pow(1.0 - part / 0.6, 3.0) else 1.0
                                at = ((if (now / 3000 % 2 == 0L) way else 1 - way) * flick * it.height).toInt()
                            }
                            strip?.let { long ->
                                canvas.clipRect(790f, 152f, 1662f, 786f)
                                canvas.drawBitmap(long, 790f, 152f - at % (long.height - 634), paint)
                                return@let
                            }
                            if (strip == null) {
                            val zone = RectF(it.width * 0.342f, it.height * 0.16f, it.width * 0.708f, it.height * 0.763f)
                            canvas.clipRect(zone); canvas.drawColor(Color.rgb(185, 185, 185))
                            val shift = at % (it.height * 0.371f)
                            for (k in 0..2) canvas.drawBitmap(it, 0f, k * it.height * 0.371f - shift, paint.also { _ -> canvas.save(); canvas.clipRect(zone.left, zone.top + k * it.height * 0.371f - shift, zone.right, zone.top + (k + 1) * it.height * 0.371f - shift) }).also { canvas.restore() }
                            }
                        }
                    }
                } finally { try { holder.unlockCanvasAndPost(canvas) } catch (_: IllegalStateException) {} }
            }
        }
    }
    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit
    override fun surfaceDestroyed(holder: SurfaceHolder) { running = false }
}

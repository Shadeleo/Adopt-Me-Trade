package fr.shadeleo.petvalues.android

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.*
import android.view.inputmethod.EditorInfo
import android.widget.*
import fr.shadeleo.petvalues.*

/** Attend un appui sur un pet du jeu. Pendant ce temps, l'appui n'arrive pas dans le jeu. */
class PetPicker(private val context: Context, private val windows: WindowManager, private val current: () -> Reading?, private val onPick: (SlotValue?) -> Unit) {
    private var view: View? = null

    fun start() {
        view = View(context).apply {
            setOnTouchListener { _, event ->
                if (event.actionMasked == MotionEvent.ACTION_UP) {
                    val x = event.rawX.toInt(); val y = event.rawY.toInt()
                    val slot = current()?.labels?.firstOrNull { x in it.box.x until it.box.right && y in it.box.y until it.box.bottom }
                    stop()
                    onPick(slot)
                }
                true
            }
        }
        windows.addView(view, WindowManager.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT))
    }

    fun stop() { view?.let(windows::removeView); view = null }
}

/** La même petite fenêtre que sur PC pour corriger un pet : son image, son nom, sa value. */
class EditCard(
    base: Context, private val windows: WindowManager, private val slot: SlotValue, private val image: Bitmap?, private val database: PetDatabase,
    private val system: ValueSystem, private val onReset: () -> Unit, private val onSave: (Correction) -> Unit, private val onClose: () -> Unit,
) {
    private val context = ContextThemeWrapper(base, android.R.style.Theme_DeviceDefault_Light)
    private val badges = slot.badges ?: Badges()
    private var pet = database.pets.firstOrNull { it.id == slot.id }
    private val start = pet
    private fun valueOf(pet: PetEntry?) = pet?.valueOf(system, badges.growth, badges.fly, badges.ride)

    private val card = object : FrameLayout(context) {
        init { setWillNotDraw(false) }
        override fun onDraw(canvas: Canvas) = pen(canvas) { editCard(badges, system) { image?.let { canvas.drawBitmap(it, null, RectF(22f, 22f, 122f, 122f), null) } } }
        override fun dispatchKeyEvent(event: KeyEvent): Boolean {
            if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) { close(); return true }
            return super.dispatchKeyEvent(event)
        }
    }

    private fun <T : EditText> field(view: T, text: String, size: Float) = view.apply {
        setText(text)
        typeface = context.gameFont()
        setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, size)
        setTextColor(Skin.Ink)
        includeFontPadding = false
        setSingleLine()
        gravity = Gravity.CENTER_VERTICAL
        imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_ACTION_DONE
        paint(this, Skin.White)
        setPadding(context.dp(12), 0, context.dp(8), 0)
    }

    private fun paint(field: EditText, color: Int) {
        field.background = GradientDrawable().apply { setColor(color); cornerRadius = context.dp(8).toFloat(); setStroke(context.dp(3), Skin.Frame) }
    }

    private val name = field(AutoCompleteTextView(context), slot.pet.orEmpty(), 18f)
    private val value = field(EditText(context), slot.value?.let(::formatAmount).orEmpty(), 30f).apply {
        inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        keyListener = android.text.method.DigitsKeyListener.getInstance("0123456789.,\u202F\u00A0 ")
        contentDescription = "Value"
    }

    private val fit = minOf(1f, context.resources.displayMetrics.widthPixels * 0.96f / context.dp(EDIT_WIDE))
    private val width = (context.dp(EDIT_WIDE) * fit).toInt(); private val height = (context.dp(EDIT_TALL) * fit).toInt()

    fun open() {
        fun place(view: View, x: Int, y: Int, w: Int, h: Int) =
            card.addView(view, FrameLayout.LayoutParams(context.dp(w), context.dp(h)).apply { leftMargin = context.dp(x); topMargin = context.dp(y) })
        fun button(icon: Icon, title: String, paint: Tint, x: Int, action: () -> Unit) =
            place(DrawnButton(context, title, action) { w, h, press -> iconButton(w, h, icon, paint, press) }, x, 130, 52, 38)
        name.contentDescription = "Nom"
        name.threshold = 1
        name.setAdapter(object : ArrayAdapter<String>(context, android.R.layout.simple_list_item_1), Filterable {
            override fun getFilter() = object : Filter() {
                override fun performFiltering(text: CharSequence?) = FilterResults().apply { values = database.suggest(text?.toString().orEmpty()).map { it.name }; count = (values as List<*>).size }
                override fun publishResults(text: CharSequence?, results: FilterResults) { clear(); (results.values as List<*>?)?.forEach { add(it as String) }; notifyDataSetChanged() }
            }
        })
        name.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                val typed = database.named(s.toString())
                if (typed != null && typed.id != pet?.id) { pet = typed; value.setText(valueOf(typed)?.let(::formatAmount).orEmpty()) }
                if (typed == null && pet?.name != s.toString().trim()) pet = null
                name.setTextColor(Skin.Ink)
            }
        })
        value.setOnEditorActionListener { _, _, _ -> save(); true }
        place(name, 144, 16, 240, 40)
        place(value, 178, 66, 206, 48)
        button(Icon.CLOSE, "Annuler", Skin.Red, 212) { close() }
        button(Icon.UNDO, "Remettre la value du site", Skin.Blue, 272) { onReset(); close() }
        button(Icon.CHECK, "Enregistrer", Skin.Green, 332) { save() }
        // Sur un écran étroit, toute la fenêtre rétrécit.
        card.pivotX = 0f; card.pivotY = 0f; card.scaleX = fit; card.scaleY = fit
        val frame = FrameLayout(context).apply { clipChildren = false; addView(card, FrameLayout.LayoutParams(context.dp(EDIT_WIDE), context.dp(EDIT_TALL))) }
        // En haut : le clavier ne la cache pas.
        windows.addView(frame, WindowManager.LayoutParams(width, height, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL, PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = context.dp(12)
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE
        })
        shown = frame
        (if (slot.pet == null) name else value).run { requestFocus(); selectAll() }
    }

    private var shown: View? = null

    fun close() { shown?.let(windows::removeView) ?: return; shown = null; onClose() }

    private fun save() {
        val amount = readAmount(value.text.toString())
        val typed = name.text.toString().trim()
        when {
            amount == null -> { paint(value, 0xFFFFC9CF.toInt()); value.requestFocus() }
            // Un nom inconnu serait ambigu : on le montre au lieu de l'enregistrer.
            pet == null && typed.isNotEmpty() && start != null -> { name.setTextColor(Skin.Red.face); name.requestFocus() }
            else -> {
                val same = valueOf(pet)?.let { formatAmount(it) == formatAmount(amount) } == true
                val shark = if (system == ValueSystem.FROST) amount * SHARK_PER_FROST else amount
                onSave(Correction(pet, shark.takeIf { !same }, typed))
                close()
            }
        }
    }
}

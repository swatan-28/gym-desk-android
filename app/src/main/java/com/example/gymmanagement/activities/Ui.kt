package com.example.gymmanagement.activities

import android.app.DatePickerDialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AlertDialog
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.core.widget.doAfterTextChanged
import com.example.gymmanagement.R
import com.example.gymmanagement.database.GymDb
import com.example.gymmanagement.repositories.GymRepository
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import java.time.LocalDate
import java.util.concurrent.Executors

internal val background = Executors.newSingleThreadExecutor()
internal val Context.session get() = getSharedPreferences("gym_session", Context.MODE_PRIVATE)
internal fun Context.dp(n: Int) = (resources.displayMetrics.density * n + .5f).toInt()
internal fun Context.text(value: String, size: Float = 14f, bold: Boolean = false, muted: Boolean = false) = TextView(this).apply {
    text = value; textSize = size; setTextColor(getColor(if (muted) R.color.muted else R.color.ink));
    if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    includeFontPadding = true
}
internal fun Context.button(label: String, primary: Boolean = false, action: () -> Unit) = MaterialButton(this, null,
    if (primary) com.google.android.material.R.attr.materialButtonStyle else com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
    text = label; isAllCaps = false; minHeight = dp(52); minimumHeight = dp(52); cornerRadius = dp(10)
    if (!primary) { strokeColor = ColorStateList.valueOf(getColor(R.color.border)); setTextColor(getColor(R.color.ink)) }
    setOnClickListener { action() }
}
internal fun Context.column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
internal const val PHONE = InputType.TYPE_CLASS_PHONE
internal const val EMAIL = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
internal const val MONEY = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
internal const val NUMBER = InputType.TYPE_CLASS_NUMBER
internal const val PASSWORD = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
internal const val WORDS = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
internal val TextInputEditText.value get() = (tag as java.util.concurrent.atomic.AtomicReference<*>).get().toString()

internal class Form(val context: Context, val box: LinearLayout = context.column()) {
    fun field(label: String, value: String = "", kind: Int = WORDS): TextInputEditText {
        val layout = TextInputLayout(context, null, com.google.android.material.R.attr.textInputOutlinedStyle).apply {
            hint = label; boxBackgroundMode = TextInputLayout.BOX_BACKGROUND_OUTLINE
            if (kind == PASSWORD) { endIconMode = TextInputLayout.END_ICON_PASSWORD_TOGGLE; isSaveEnabled = false }
        }
        val input = TextInputEditText(layout.context).apply { inputType = kind; setSingleLine(true); setText(value); isSaveEnabled = kind != PASSWORD }
        val snapshot = java.util.concurrent.atomic.AtomicReference(value)
        input.tag = snapshot
        input.doAfterTextChanged { snapshot.set(it?.toString().orEmpty()) }
        layout.addView(input, LinearLayout.LayoutParams(-1, -2))
        box.addView(layout, LinearLayout.LayoutParams(-1, -2).apply { topMargin = context.dp(10) })
        return input
    }
    fun date(label: String, initial: String = "", optional: Boolean = false, changed: (() -> Unit)? = null): () -> String {
        var value = initial
        val chooser = context.button("$label: ${value.ifBlank { "Choose date" }}") {
            val start = runCatching { LocalDate.parse(value) }.getOrDefault(LocalDate.now())
            DatePickerDialog(context, { _, y, m, d ->
                value = LocalDate.of(y, m + 1, d).toString()
                (box.findViewWithTag<View>(label) as? TextView)?.text = "$label: $value"; changed?.invoke()
            }, start.year, start.monthValue - 1, start.dayOfMonth).show()
        }.apply { tag = label }
        box.addView(chooser)
        if (optional) box.addView(context.button("Clear ${label.lowercase()}") { value = ""; chooser.text = "$label: Choose date"; changed?.invoke() })
        return { value }
    }
    fun select(label: String, choices: List<String>, initial: Int = 0, changed: ((Int) -> Unit)? = null): () -> Int {
        require(choices.isNotEmpty())
        var index = initial.coerceIn(choices.indices)
        val button = context.button("$label: ${choices[index]}") {
            MaterialAlertDialogBuilder(context).setTitle(label).setSingleChoiceItems(choices.toTypedArray(), index) { dialog, which ->
                index = which; (box.findViewWithTag<View>(label) as? TextView)?.text = "$label: ${choices[index]}"
                dialog.dismiss(); changed?.invoke(index)
            }.setNegativeButton("Cancel", null).show()
        }.apply { tag = label }
        box.addView(button)
        return { index }
    }
    fun check(label: String, initial: Boolean): () -> Boolean {
        val snapshot = java.util.concurrent.atomic.AtomicBoolean(initial)
        val view = com.google.android.material.checkbox.MaterialCheckBox(context).apply {
            text = label; isChecked = initial; minHeight = context.dp(48); setOnCheckedChangeListener { _, b -> snapshot.set(b) }
        }
        box.addView(view)
        return { snapshot.get() }
    }
    fun note(text: String) { box.addView(context.text(text, 14f, muted = true).apply { setPadding(0, context.dp(8), 0, context.dp(8)) }) }
    fun dialog(title: String): AlertDialog {
        box.setPadding(context.dp(20), context.dp(4), context.dp(20), context.dp(8))
        val scroll = ScrollView(context).apply { isFillViewport = true; addView(box, ViewGroup.LayoutParams(-1, -2)) }
        return MaterialAlertDialogBuilder(context).setTitle(title).setView(scroll).setNegativeButton("Cancel", null).setPositiveButton("Save", null).create().also { d ->
            d.setOnShowListener { d.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE) }
        }
    }
}

abstract class DeskActivity : AppCompatActivity() {
    internal val repo by lazy { database(applicationContext) }
    private companion object {
        private var singleton: GymRepository? = null
        @Synchronized fun database(context: Context): GymRepository = singleton ?: GymRepository(GymDb(context)).also { singleton = it }
    }
    private var pending = 0
    protected open fun busy(state: Boolean) {}
    protected fun insets(view: View) {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, view).apply {
            val light = resources.configuration.uiMode and 0x30 != 0x20
            isAppearanceLightStatusBars = light; isAppearanceLightNavigationBars = light
        }
        ViewCompat.setOnApplyWindowInsetsListener(view) { v, i ->
            val frame = i.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime())
            v.updatePadding(left = frame.left, top = frame.top, right = frame.right, bottom = frame.bottom)
            WindowInsetsCompat.CONSUMED
        }
        ViewCompat.requestApplyInsets(view)
    }
    protected fun message(text: String) { Toast.makeText(this, text, Toast.LENGTH_SHORT).show() }
    protected fun <T> run(work: () -> T, done: (T) -> Unit = {}, failed: ((String) -> Unit)? = null) {
        pending++; busy(true)
        background.execute {
            val result = runCatching(work)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                pending--; busy(pending > 0)
                result.fold(done) { e ->
                    val text = if (e is IllegalArgumentException) e.message ?: "Check your entries." else "Could not complete that action. Try again."
                    if (failed != null) failed(text) else message(text)
                }
            }
        }
    }
    internal fun save(form: Form, title: String, work: () -> Unit, then: () -> Unit) {
        val error = text("", 14f).apply { setTextColor(getColor(R.color.accent)); visibility = View.GONE }
        form.box.addView(error, 0)
        val dialog = form.dialog(title)
        form.box.setTag(R.id.page, dialog)
        dialog.show()
        val ok = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
        ok.setOnClickListener {
            ok.isEnabled = false; dialog.setCancelable(false); dialog.getButton(AlertDialog.BUTTON_NEGATIVE).isEnabled = false
            fun View.enableTree(enabled: Boolean) {
                isEnabled = enabled
                if (this is ViewGroup) for (i in 0 until childCount) getChildAt(i).enableTree(enabled)
            }
            form.box.enableTree(false)
            run(work, { dialog.dismiss(); then() }) { why ->
                dialog.setCancelable(true); ok.isEnabled = true; dialog.getButton(AlertDialog.BUTTON_NEGATIVE).isEnabled = true
                form.box.enableTree(true); error.visibility = View.VISIBLE; error.text = why
                (form.box.parent as? ScrollView)?.smoothScrollTo(0, 0)
            }
        }
    }
}

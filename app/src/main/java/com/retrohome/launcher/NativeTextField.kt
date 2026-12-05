package com.retrohome.launcher

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.text.method.PasswordTransformationMethod
import android.text.method.SingleLineTransformationMethod
import android.util.TypedValue
import android.view.KeyEvent
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.res.ResourcesCompat
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What a field holds: decides the keyboard (capitals, suggestions) and whether it's hidden. */
enum class FieldKind { NAME, PLAIN, PASSWORD }

/** EditText that reports Back / B, which reach the field before the keyboard does. */
private class FieldEditText(ctx: Context) : EditText(ctx) {
    var onLeave: () -> Unit = {}

    override fun onKeyPreIme(keyCode: Int, event: KeyEvent): Boolean {
        if ((keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_BUTTON_B) && isFocused) {
            val keyboardShown = rootWindowInsets?.isVisible(WindowInsets.Type.ime()) == true
            if (!keyboardShown) {
                // Keyboard already closed: B / Back just stops editing (it doesn't leave the page)
                if (event.action == KeyEvent.ACTION_UP) onLeave()
                return true
            }
            // The keyboard closes itself on this Back; stop editing once it has
            if (event.action == KeyEvent.ACTION_UP) post { onLeave() }
        }
        return super.onKeyPreIme(keyCode, event)
    }
}

private class FieldHolder {
    var et: FieldEditText? = null
    var syncing = false
}

/**
 * Text field built on Android's own EditText.
 *
 * Why not a Compose text field: on a landscape handheld the keyboard opens full screen with its own
 * edit box, and Compose fields don't keep that box up to date — pressing ⌫ deleted the text in the
 * app but the keyboard's box still showed it, so deleting seemed to do nothing. EditText is what
 * keyboards are built for, so typing, deleting and pasting all work there.
 *
 * With a controller the field is one button: moving over it never opens the keyboard; A or a tap
 * starts editing. Done on the keyboard finishes (and calls [onDone]); Back / B closes the keyboard
 * and keeps what you typed.
 */
@Composable
fun NativeTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    kind: FieldKind = FieldKind.PLAIN,
    maxLength: Int = 0,
    /** Start editing (keyboard open) as soon as it appears, e.g. in a dialog made for typing. */
    autoEdit: Boolean = false,
    /** Select the whole text when editing starts, so typing replaces it. */
    selectAll: Boolean = false,
    onDone: ((String) -> Unit)? = null,
    /** PASSWORD fields: show the text instead of dots. */
    revealed: Boolean = false,
) {
    val ctx = LocalContext.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val holder = remember { FieldHolder() }
    val focus = remember { FocusRequester() }
    val imm = remember { ctx.getSystemService(InputMethodManager::class.java) }
    val change = rememberUpdatedState(onValueChange)
    val done = rememberUpdatedState(onDone)
    var editing by remember { mutableStateOf(false) }

    fun stopEditing() {
        val et = holder.et ?: return
        if (!editing) return
        editing = false
        imm.hideSoftInputFromWindow(et.windowToken, 0)
        et.clearFocus()
        et.isFocusable = false
        et.isFocusableInTouchMode = false
        // Back to the field's button, so the D-pad carries on from here
        scope.launch { delay(40); runCatching { focus.requestFocus() } }
    }

    fun startEditing() {
        val et = holder.et ?: return
        if (editing) { imm.showSoftInput(et, 0); return } // keyboard was closed by its own button
        editing = true
        et.isFocusable = true
        et.isFocusableInTouchMode = true
        scope.launch {
            delay(40)
            et.requestFocus()
            if (selectAll) et.selectAll() else et.setSelection(et.text.length)
            // The window may still be getting focus (dialog just opened): try a few times
            repeat(4) {
                if (et.hasWindowFocus()) { imm.showSoftInput(et, 0); return@launch }
                delay(120)
            }
            imm.showSoftInput(et, 0)
        }
    }

    if (autoEdit) LaunchedEffect(Unit) { delay(200); startEditing() }

    val active = editing
    val borderColor by animateColorAsState(if (active) Color.White else Palette.Border, tween(Motion.FAST), label = "fieldBorder")
    val shape = RoundedCornerShape(10.dp)

    Box(modifier) {
        Column(
            Modifier
                .fillMaxWidth()
                .border(if (active) 2.dp else 1.dp, borderColor, shape)
                .padding(horizontal = 14.dp, vertical = 8.dp),
        ) {
            Text(
                label, color = if (active) Color.White else Palette.TextDim,
                fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
            )
            Spacer(Modifier.height(2.dp))
            AndroidView(
                modifier = Modifier.fillMaxWidth(),
                factory = { c ->
                    FieldEditText(c).apply {
                        background = null
                        setPadding(0, 0, 0, 0)
                        inputType = when (kind) {
                            FieldKind.NAME -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
                            FieldKind.PLAIN -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                            FieldKind.PASSWORD -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                        }
                        isSingleLine = true
                        maxLines = 1
                        // setSingleLine swaps in its own transformation and quietly undid the
                        // password dots: hidden fields get them back here (shown with [revealed])
                        if (kind == FieldKind.PASSWORD && !revealed) transformationMethod = PasswordTransformationMethod.getInstance()
                        imeOptions = EditorInfo.IME_ACTION_DONE
                        setTextColor(Palette.Text.toArgb())
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                        runCatching { ResourcesCompat.getFont(c, R.font.plus_jakarta_sans) }.getOrNull()?.let { typeface = it }
                        highlightColor = Palette.Accent.copy(alpha = 0.35f).toArgb()
                        textCursorDrawable = GradientDrawable().apply {
                            setColor(Palette.Accent.toArgb())
                            setSize(with(density) { 2.dp.roundToPx() }, 1)
                        }
                        if (maxLength > 0) filters = arrayOf(InputFilter.LengthFilter(maxLength))
                        setText(value)
                        // Not reachable with the D-pad: the Compose button above starts editing
                        isFocusable = false
                        isFocusableInTouchMode = false
                        addTextChangedListener(object : TextWatcher {
                            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                            override fun afterTextChanged(s: Editable?) {
                                if (!holder.syncing) change.value(s?.toString().orEmpty())
                            }
                        })
                        setOnEditorActionListener { v, actionId, _ ->
                            if (actionId == EditorInfo.IME_ACTION_DONE || actionId == EditorInfo.IME_NULL) {
                                val text = v.text.toString()
                                stopEditing()
                                done.value?.invoke(text)
                                true
                            } else false
                        }
                        onLeave = { stopEditing() }
                        holder.et = this
                    }
                },
                update = { et ->
                    if (kind == FieldKind.PASSWORD) {
                        val want = if (revealed) SingleLineTransformationMethod.getInstance() else PasswordTransformationMethod.getInstance()
                        if (et.transformationMethod !== want) {
                            et.transformationMethod = want
                            et.setSelection(et.text.length)
                        }
                    }
                    // Only when the text was changed from outside (or trimmed / limited by the owner)
                    if (et.text.toString() != value) {
                        holder.syncing = true
                        et.setText(value)
                        et.setSelection(et.text.length)
                        holder.syncing = false
                    }
                },
            )
        }
        // The field as one controller button (and the tap target): A / tap = edit
        Box(
            Modifier
                .matchParentSize()
                .focusRequester(focus)
                .tvClickable(shape, 1.0f) { startEditing() },
        )
    }
}

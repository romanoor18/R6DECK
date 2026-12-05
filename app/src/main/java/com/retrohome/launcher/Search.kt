package com.retrohome.launcher

import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import androidx.compose.foundation.layout.imePadding
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.res.ResourcesCompat
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.delay

/**
 * Search panel: drops down from the top with a spring, results (games & apps) appear
 * one by one while you type, and the matching part of each title is highlighted.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun SearchOverlay(
    visible: Boolean,
    games: List<HomeItem>,
    apps: List<AppEntry>,
    onLaunch: (HomeItem) -> Unit,
    onClose: () -> Unit,
) {
    AnimatedVisibility(visible, enter = fadeIn(tween(Motion.MEDIUM)), exit = fadeOut(tween(Motion.MEDIUM))) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color(0xD9050608))
                .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onClose)
        )
    }
    AnimatedVisibility(
        visible,
        enter = slideInVertically(spring(dampingRatio = 0.78f, stiffness = 300f)) { -it / 4 } +
            fadeIn(tween(Motion.MEDIUM)) + scaleIn(spring(dampingRatio = 0.8f, stiffness = 300f), initialScale = 0.96f),
        exit = slideOutVertically(tween(Motion.FAST)) { -it / 6 } + fadeOut(tween(Motion.FAST)) + scaleOut(tween(Motion.FAST), 0.97f),
    ) {
        var query by remember { mutableStateOf("") }

        val pool = remember(games, apps) {
            games + apps.map { HomeItem.AppItem(it, PinnedApp(it.pkg)) }
        }
        val results = remember(query, pool) {
            val q = query.trim()
            if (q.isEmpty()) pool.filterIsInstance<HomeItem.GameItem>().filter { it.lastUsed > 0 }
                .sortedByDescending { it.lastUsed }.take(6)
            else pool.filter { it.title.contains(q, ignoreCase = true) }
                .sortedWith(compareByDescending<HomeItem> { it.title.startsWith(q, ignoreCase = true) }.thenBy { it.title.lowercase() })
                .take(40)
        }

        // imePadding: the panel stays above the on-screen keyboard and the results shrink to fit
        Box(Modifier.fillMaxSize().imePadding().padding(top = 22.dp, bottom = 10.dp), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier
                    .width(560.dp)
                    .focusProperties { exit = { FocusRequester.Cancel } }
                    .focusGroup()
                    .onPreviewKeyEvent {
                        if (it.type == KeyEventType.KeyDown && it.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_BUTTON_B) {
                            onClose(); true
                        } else false
                    }
            ) {
                // Search field
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(22.dp))
                        .background(Color(0xF0171A22))
                        .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(22.dp))
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AppIcon(Ic.Search, size = 20.dp, tint = Palette.TextDim)
                    Spacer(Modifier.width(12.dp))
                    NativeSearchField(
                        value = query,
                        onValueChange = { query = it },
                        onSearch = { results.firstOrNull()?.let(onLaunch) },
                        modifier = Modifier.weight(1f),
                    )
                    AnimatedVisibility(query.isNotEmpty(), enter = scaleIn() + fadeIn(), exit = scaleOut() + fadeOut()) {
                        Box(
                            Modifier.size(28.dp).tvClickable(RoundedCornerShape(50), 1.1f) { query = "" }
                                .background(Color.White.copy(alpha = 0.1f)),
                            contentAlignment = Alignment.Center,
                        ) { AppIcon(Ic.Close, size = 13.dp) }
                    }
                }

                Spacer(Modifier.padding(top = 10.dp))

                // Results
                AnimatedContent(
                    targetState = results.isEmpty() to query.isBlank(),
                    transitionSpec = { fadeIn(tween(Motion.MEDIUM)).togetherWith(fadeOut(tween(Motion.FAST))) },
                    label = "results",
                ) { (empty, blank) ->
                    when {
                        empty && blank -> Text(
                            "Type to find any game or app",
                            color = Palette.TextFaint, fontSize = 12.sp, modifier = Modifier.padding(16.dp),
                        )
                        empty -> Text(
                            "No results for \"${query.trim()}\"",
                            color = Palette.TextDim, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(16.dp),
                        )
                        else -> Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(22.dp))
                                .background(Color(0xE6121419))
                                .border(1.dp, Palette.Border, RoundedCornerShape(22.dp))
                        ) {
                            if (blank) Text(
                                "RECENTLY PLAYED", color = Palette.TextFaint, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 1.2.sp, modifier = Modifier.padding(start = 16.dp, top = 12.dp),
                            )
                            // New results fade in; results scrolled into view later are there at once
                            val entranceOver = rememberEntranceOver(query.trim())
                            LazyColumn(
                                Modifier.heightIn(max = 320.dp),
                                contentPadding = PaddingValues(8.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                itemsIndexed(results, key = { _, it -> it.key }) { i, item ->
                                    ResultRow(item, query.trim(), Modifier.animateItem().enterAnim(i, key = item.key, dx = 0.dp, dy = 10.dp, step = 25, skip = entranceOver)) {
                                        onLaunch(item)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Search box backed by a real EditText so we can tell the keyboard NOT to go full-screen
 * (in landscape Android otherwise covers the whole UI with its own text box).
 */
@Composable
private fun NativeSearchField(value: String, onValueChange: (String) -> Unit, onSearch: () -> Unit, modifier: Modifier) {
    val onChange by rememberUpdatedState(onValueChange)
    val onGo by rememberUpdatedState(onSearch)
    var view by remember { mutableStateOf<EditText?>(null) }
    DisposableEffect(Unit) {
        onDispose {
            view?.let { v ->
                v.context.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(v.windowToken, 0)
            }
        }
    }
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            EditText(ctx).apply {
                background = null
                setPadding(0, 0, 0, 0)
                isSingleLine = true
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_FULLSCREEN
                hint = "Search games & apps"
                setTextColor(Palette.Text.toArgb())
                setHintTextColor(Palette.TextFaint.toArgb())
                textSize = 16f
                ResourcesCompat.getFont(ctx, R.font.plus_jakarta_sans)?.let { typeface = Typeface.create(it, 600, false) }
                textCursorDrawable = GradientDrawable().apply {
                    setColor(Palette.Accent.toArgb())
                    setSize((2 * resources.displayMetrics.density).toInt(), 0)
                }
                addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                    override fun afterTextChanged(s: Editable?) { onChange(s?.toString().orEmpty()) }
                })
                setOnEditorActionListener { _, id, _ ->
                    if (id == EditorInfo.IME_ACTION_SEARCH) { onGo(); true } else false
                }
                // Focus & raise the keyboard once the panel has slid in
                postDelayed({
                    requestFocus()
                    ctx.getSystemService(InputMethodManager::class.java)?.showSoftInput(this, InputMethodManager.SHOW_IMPLICIT)
                }, 180)
                view = this
            }
        },
        update = { v ->
            if (v.text.toString() != value) {
                v.setText(value)
                v.setSelection(value.length)
            }
        },
    )
}

@Composable
private fun ResultRow(item: HomeItem, q: String, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier
            .fillMaxWidth()
            .tvClickable(RoundedCornerShape(14.dp), 1.02f, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val thumb = Modifier.size(40.dp).clip(RoundedCornerShape(10.dp))
        when (item) {
            is HomeItem.GameItem -> GameArt(item.game, item.system, thumb, letterSize = 16)
            is HomeItem.AppItem -> {
                val icon = rememberAppIcon(item.app.pkg)
                Box(thumb, contentAlignment = Alignment.Center) { if (icon != null) Image(icon, null, Modifier.size(38.dp)) }
            }
            is HomeItem.DealItem -> AsyncImage(item.deal.image, null, thumb, contentScale = ContentScale.Crop)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                highlight(item.title, q), color = Palette.Text, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                when (item) {
                    is HomeItem.GameItem -> item.system?.name ?: "Game"
                    is HomeItem.AppItem -> if (item.app.isGame) "Android game" else "App"
                    is HomeItem.DealItem -> "Play Store sale"
                },
                color = Palette.TextFaint, fontSize = 10.5.sp, fontWeight = FontWeight.Medium,
            )
        }
        AppIcon(Ic.ChevronRight, size = 16.dp, tint = Palette.TextFaint)
    }
}

/** Bold + pink on the part of the title that matches the query. */
private fun highlight(title: String, q: String) = buildAnnotatedString {
    val i = if (q.isEmpty()) -1 else title.indexOf(q, ignoreCase = true)
    if (i < 0) { append(title); return@buildAnnotatedString }
    append(title.substring(0, i))
    withStyle(SpanStyle(color = Palette.Accent, fontWeight = FontWeight.ExtraBold)) { append(title.substring(i, i + q.length)) }
    append(title.substring(i + q.length))
}

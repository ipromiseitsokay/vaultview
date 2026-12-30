package com.vaultview.app.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * A search box that only starts typing once you press it (A or a tap),
 * so moving the D-pad across it never pops the keyboard up by accident.
 */
@Composable
fun SearchBox(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    onSubmit: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
    autoFocus: Boolean = false,
    startTyping: Boolean = false,
) {
    if (com.vaultview.app.data.Settings.ownKeyboard) {
        OwnSearchBox(query, onQueryChange, placeholder, onSubmit, onClear, modifier, autoFocus, startTyping)
        return
    }
    var editing by remember { mutableStateOf(startTyping) }
    var hadFocus by remember { mutableStateOf(false) }
    var focusedAt by remember { mutableStateOf(0L) }
    val field = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val shape = Corner

    AnimatedContent(
        targetState = editing,
        transitionSpec = { fadeIn(tween(160)) togetherWith fadeOut(tween(120)) },
        label = "search",
        modifier = modifier,
    ) { isEditing ->
        if (!isEditing) {
            Row(
                Modifier.fillMaxWidth().height(44.dp)
                    .then(if (autoFocus) Modifier.initialFocus() else Modifier)
                    .onFocusChanged { if (it.isFocused) focusedAt = android.os.SystemClock.uptimeMillis() }
                    .focusRing()
                    .clip(shape)
                    .background(PanelHi)
                    .clickable {
                        // Only a deliberate press opens typing, not one that arrives as the highlight lands here.
                        if (android.os.SystemClock.uptimeMillis() - focusedAt > 450) { hadFocus = false; editing = true }
                    }
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Search, null, tint = Muted)
                Spacer(Modifier.width(12.dp))
                Text(
                    query.ifEmpty { placeholder },
                    color = if (query.isEmpty()) Muted else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                )
                if (query.isNotEmpty()) {
                    IconPlate(Icons.Filled.Close, "Clear", onClear)
                }
            }
        } else {
            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                placeholder = { Text(placeholder) },
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                trailingIcon = { if (query.isNotEmpty()) IconPlate(Icons.Filled.Close, "Clear", onClear) },
                singleLine = true,
                shape = shape,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSubmit(); keyboard?.hide(); editing = false }),
                modifier = Modifier.fillMaxWidth().focusRequester(field).onFocusChanged {
                    if (it.isFocused) hadFocus = true else if (hadFocus) editing = false
                },
            )
            LaunchedEffect(Unit) { runCatching { field.requestFocus(); keyboard?.show() } }
        }
    }
}

/** The search box for the app's own keyboard: it stays put and highlighted while you type. */
@Composable
private fun OwnSearchBox(
    query: String, onQueryChange: (String) -> Unit, placeholder: String, onSubmit: () -> Unit, onClear: () -> Unit,
    modifier: Modifier, autoFocus: Boolean, startTyping: Boolean,
) {
    var focusedAt by remember { mutableLongStateOf(0L) }
    val (typing, open) = rememberTyping(placeholder, query, onQueryChange) { onSubmit() }
    LaunchedEffect(Unit) { if (startTyping) open() }
    Row(
        modifier.fillMaxWidth().height(44.dp)
            .then(if (autoFocus || startTyping) Modifier.initialFocus(whileTyping = true) else Modifier)
            .onFocusChanged { if (it.isFocused) focusedAt = android.os.SystemClock.uptimeMillis() }
            .focusRing().clip(Corner).background(PanelHi)
            .then(if (typing) Modifier.border(2.dp, Accent, Corner) else Modifier)
            // Only a deliberate press opens typing, not one that arrives as the highlight lands here.
            .clickable { if (android.os.SystemClock.uptimeMillis() - focusedAt > 450) open() }
            .padding(start = 14.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(SearchLineIcon, null, Modifier.size(20.dp), tint = Muted)
        Spacer(Modifier.width(10.dp))
        if (typing) TypedText(query, placeholder, false, Modifier.weight(1f))
        else Text(query.ifEmpty { placeholder }, color = if (query.isEmpty()) Muted else Ink, style = MaterialTheme.typography.bodyLarge,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (query.isNotEmpty()) IconPlate(Icons.Filled.Close, "Clear", onClear)
    }
}

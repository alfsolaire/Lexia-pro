package com.lexia.player.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Recherche à la télécommande : un simple bouton tant qu'on ne clique pas dessus, pour que le clavier
 * ne s'ouvre pas en passant. OK ouvre la saisie ; Retour, ▲ ou ▼ la referment.
 * [onSearch] renvoie true s'il a déplacé la sélection (vers les résultats) ; sinon elle revient sur le bouton.
 */
@Composable
fun TvSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    onSearch: () -> Boolean,
) {
    val focusManager = LocalFocusManager.current
    val button = remember { FocusRequester() }
    val field = remember { FocusRequester() }
    var editing by remember { mutableStateOf(false) }
    var backToButton by remember { mutableStateOf(false) }

    fun close() {
        backToButton = true
        editing = false
    }

    LaunchedEffect(editing) {
        if (editing) {
            runCatching { field.requestFocus() }
        } else if (backToButton) {
            backToButton = false
            runCatching { button.requestFocus() }
        }
    }

    if (editing) {
        var hadFocus by remember { mutableStateOf(false) }
        BackHandler { close() }
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            label = { Text(label) },
            singleLine = true,
            colors = tvFieldColors(),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { if (!onSearch()) close() }),
            modifier = modifier.fillMaxWidth()
                .focusRequester(field)
                .onFocusChanged {
                    if (it.isFocused) hadFocus = true else if (hadFocus) editing = false
                }
                .onPreviewKeyEvent { event ->
                    val direction = when (event.key) {
                        Key.DirectionDown -> FocusDirection.Down
                        Key.DirectionUp -> FocusDirection.Up
                        else -> return@onPreviewKeyEvent false
                    }
                    if (event.type == KeyEventType.KeyDown && !focusManager.moveFocus(direction)) close()
                    true
                },
        )
    } else {
        FocusCard(
            onClick = { editing = true },
            focusScale = 1.02f,
            modifier = modifier.fillMaxWidth().focusRequester(button),
        ) {
            Text(
                "🔍  " + value.ifBlank { label },
                color = if (value.isBlank()) TextDim else TextMain,
                fontSize = 16.sp, fontWeight = FontWeight.Medium,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            )
        }
    }
}

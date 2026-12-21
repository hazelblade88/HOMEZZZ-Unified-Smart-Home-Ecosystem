package com.homezzz.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Send
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.homezzz.app.ChatMsg
import com.homezzz.app.MainViewModel
import com.homezzz.app.UiState

private val Suggestions = listOf(
    "Turn the light on at 7 pm every day",
    "Turn everything off at 11 pm",
    "Turn on the fan for 30 minutes",
    "What is on right now?"
)

@Composable
fun ChatScreen(ui: UiState, vm: MainViewModel, padding: PaddingValues) {
    var draft by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    val last = ui.chat.lastOrNull()

    LaunchedEffect(ui.chat.size, last?.text?.length) {
        if (ui.chat.isNotEmpty()) listState.animateScrollToItem(ui.chat.lastIndex)
    }

    val send = {
        if (draft.isNotBlank() && !ui.chatBusy) {
            vm.sendChat(draft)
            draft = ""
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .padding(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding())
            .imePadding()
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ScreenHeader("Assistant", "Tell it what to switch, and when", Modifier.weight(1f))
            if (ui.chat.isNotEmpty()) {
                IconButton(onClick = vm::clearChat) {
                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "Clear chat")
                }
            }
        }

        if (ui.chat.isEmpty()) {
            Column(
                Modifier.weight(1f).fillMaxWidth().padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "Schedules you set here are saved on the controller, so they keep working with the PC and this phone off. " +
                        "The assistant itself runs on your PC, so it needs Jarvis Home running.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Suggestions.forEach { s ->
                    OutlinedButton(onClick = { vm.sendChat(s) }, modifier = Modifier.fillMaxWidth()) { Text(s) }
                }
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(ui.chat) { m -> Bubble(m) }
            }
        }

        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("Message") },
                maxLines = 4,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { send() })
            )
            if (ui.chatBusy) {
                IconButton(onClick = vm::stopChat) { Icon(Icons.Filled.Stop, contentDescription = "Stop") }
            } else {
                IconButton(onClick = { send() }, enabled = draft.isNotBlank()) {
                    Icon(Icons.Outlined.Send, contentDescription = "Send")
                }
            }
        }
    }
}

@Composable
private fun Bubble(m: ChatMsg) {
    val cs = MaterialTheme.colorScheme
    when (m.role) {
        "user" -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
            Surface(shape = MaterialTheme.shapes.large, color = cs.primary, modifier = Modifier.widthIn(max = 300.dp)) {
                Text(m.text, Modifier.padding(horizontal = 14.dp, vertical = 10.dp), color = cs.onPrimary)
            }
        }
        "assistant" -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
            Surface(
                shape = MaterialTheme.shapes.large,
                color = cs.surface,
                border = BorderStroke(1.dp, cs.outlineVariant),
                modifier = Modifier.widthIn(max = 300.dp)
            ) {
                Text(m.text, Modifier.padding(horizontal = 14.dp, vertical = 10.dp), color = cs.onSurface)
            }
        }
        "tool" -> Text(
            (if (m.ok) "Done: " else "Couldn't: ") + m.text,
            style = MaterialTheme.typography.bodySmall,
            color = if (m.ok) StatusGreen else cs.error
        )
        else -> Text(m.text, style = MaterialTheme.typography.bodySmall, color = cs.error)
    }
}

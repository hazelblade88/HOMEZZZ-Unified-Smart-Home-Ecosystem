package com.homezzz.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.homezzz.app.MainViewModel
import com.homezzz.app.TvItem
import com.homezzz.app.UiState

@Composable
fun TvScreen(ui: UiState, vm: MainViewModel, padding: PaddingValues) {
    LaunchedEffect(Unit) { vm.tvAuto() }

    var picker by remember { mutableStateOf<String?>(null) }   // "apps" or "inputs"

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 20.dp,
            end = 20.dp,
            top = padding.calculateTopPadding() + 16.dp,
            bottom = padding.calculateBottomPadding() + 28.dp
        ),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        item {
            ScreenHeader(
                "TV",
                if (ui.tvConnected) "LG TV connected" else "Control your LG TV over Wi-Fi",
                Modifier.fillMaxWidth()
            )
        }

        if (!ui.tvConnected) {
            item { TvSetupCard(ui, vm) }
        } else {
            item { RemoteTop(ui, vm) }
            item { DPad(vm) }
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    RemoteKey(Icons.Filled.ArrowBack, "Back") { vm.tvKey("BACK") }
                    RemoteKey(Icons.Filled.Home, "Home") { vm.tvKey("HOME") }
                }
            }
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    RemoteKey(Icons.Filled.FastRewind, "Rewind", 52) { vm.tvMedia("rewind") }
                    RemoteKey(Icons.Filled.PlayArrow, "Play", 52) { vm.tvMedia("play") }
                    RemoteKey(Icons.Filled.Pause, "Pause", 52) { vm.tvMedia("pause") }
                    RemoteKey(Icons.Filled.FastForward, "Fast forward", 52) { vm.tvMedia("fastForward") }
                }
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton({ vm.tvLaunch("netflix") }, Modifier.weight(1f)) { Text("Netflix") }
                        OutlinedButton({ vm.tvLaunch("youtube.leanback.v4") }, Modifier.weight(1f)) { Text("YouTube") }
                        OutlinedButton({ vm.tvLaunch("amazon") }, Modifier.weight(1f)) { Text("Prime") }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton({ picker = "apps"; vm.tvLoadLists() }, Modifier.weight(1f)) { Text("All apps") }
                        OutlinedButton({ picker = "inputs"; vm.tvLoadLists() }, Modifier.weight(1f)) { Text("Inputs") }
                    }
                }
            }
            item {
                TextButton(onClick = { vm.tvPowerOff() }) { Text("Turn TV off") }
            }
        }
    }

    picker?.let { kind ->
        val items = if (kind == "apps") ui.tvApps else ui.tvInputs
        PickerDialog(
            title = if (kind == "apps") "Apps" else "Inputs",
            items = items,
            loading = ui.tvBusy && items.isEmpty(),
            onPick = {
                picker = null
                if (kind == "apps") vm.tvLaunch(it.id) else vm.tvSetInput(it.id)
            },
            onDismiss = { picker = null }
        )
    }
}

@Composable
private fun TvSetupCard(ui: UiState, vm: MainViewModel) {
    var host by remember(ui.tvHost) { mutableStateOf(ui.tvHost) }
    HomeCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("TV address", style = MaterialTheme.typography.titleMedium)
            Text(
                "On the TV: Settings, Network, Wi-Fi connection, your network, to find its IP address (for example 192.168.0.120). " +
                    "Also turn on \"LG Connect Apps\" or \"Mobile TV On\" in the TV's settings. " +
                    "The first time, the TV asks \"Allow this device?\" - choose Yes.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedTextField(
                value = host,
                onValueChange = { host = it },
                singleLine = true,
                label = { Text("TV IP address") },
                modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri)
            )
            Button(
                onClick = { vm.setTvHost(host); vm.tvConnect() },
                enabled = host.isNotBlank() && !ui.tvBusy,
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (ui.tvBusy) "Connecting... watch the TV" else "Connect") }
            OutlinedButton(
                onClick = { vm.setTvHost(host); vm.tvPowerOn() },
                enabled = host.isNotBlank() && !ui.tvBusy,
                modifier = Modifier.fillMaxWidth()
            ) { Text("Turn TV on") }
        }
    }
}

@Composable
private fun RemoteTop(ui: UiState, vm: MainViewModel) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            RemoteKey(Icons.Filled.PowerSettingsNew, "Turn the TV off") { vm.tvPowerOff() }
            RemoteKey(if (ui.tvMuted) Icons.Filled.VolumeOff else Icons.Filled.VolumeUp, "Mute") { vm.tvToggleMute() }
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            RemoteKey(Icons.Filled.Remove, "Volume down", 52) { vm.tvVolumeStep(false) }
            Text(
                ui.tvVolume?.toString() ?: "--",
                style = MaterialTheme.typography.headlineMedium
            )
            RemoteKey(Icons.Filled.Add, "Volume up", 52) { vm.tvVolumeStep(true) }
        }
    }
}

@Composable
private fun DPad(vm: MainViewModel) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        RemoteKey(Icons.Filled.KeyboardArrowUp, "Up") { vm.tvKey("UP") }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            RemoteKey(Icons.Filled.KeyboardArrowLeft, "Left") { vm.tvKey("LEFT") }
            Surface(
                onClick = { vm.tvKey("ENTER") },
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(88.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text("OK", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onPrimary)
                }
            }
            RemoteKey(Icons.Filled.KeyboardArrowRight, "Right") { vm.tvKey("RIGHT") }
        }
        RemoteKey(Icons.Filled.KeyboardArrowDown, "Down") { vm.tvKey("DOWN") }
    }
}

@Composable
private fun RemoteKey(icon: ImageVector, label: String, size: Int = 60, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.size(size.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = label, tint = MaterialTheme.colorScheme.onSurface)
        }
    }
}

@Composable
private fun PickerDialog(
    title: String,
    items: List<TvItem>,
    loading: Boolean,
    onPick: (TvItem) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            if (items.isEmpty()) {
                Text(if (loading) "Loading..." else "Nothing found.")
            } else {
                LazyColumn(Modifier.heightIn(max = 380.dp)) {
                    items(items) { item ->
                        Text(
                            item.title,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickableRow { onPick(item) }
                                .padding(vertical = 14.dp),
                            style = MaterialTheme.typography.bodyLarge
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}

private fun Modifier.clickableRow(onClick: () -> Unit): Modifier =
    this.then(Modifier.clickable(onClick = onClick))

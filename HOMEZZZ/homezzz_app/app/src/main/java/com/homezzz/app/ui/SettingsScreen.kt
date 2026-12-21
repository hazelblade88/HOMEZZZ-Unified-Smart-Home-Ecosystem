package com.homezzz.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.homezzz.app.LogEntry
import com.homezzz.app.MainViewModel
import com.homezzz.app.UiState

@Composable
fun SettingsScreen(
    ui: UiState,
    vm: MainViewModel,
    padding: PaddingValues,
    onOpenWifi: () -> Unit
) {
    val dev = ui.device
    val enabled = ui.connected && dev != null
    val names = dev?.relays?.map { it.name } ?: emptyList()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 20.dp,
            end = 20.dp,
            top = padding.calculateTopPadding() + 16.dp,
            bottom = padding.calculateBottomPadding() + 28.dp
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Column {
                Text(
                    "Settings",
                    style = MaterialTheme.typography.headlineLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "Controller, display and activity",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // ------------------------------------------------ controller
        item { SectionLabel("Controller", Modifier.padding(top = 8.dp)) }
        item {
            HomeCard(Modifier.fillMaxWidth()) {
                Column {
                    InfoRow("Network", "Your home Wi-Fi")
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    InfoRow("Address", ui.host)
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    InfoRow("Status", if (ui.connected) "Connected" else "Not connected")
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    InfoRow("TV", if (ui.tvHost.isEmpty()) "Not set up" else ui.tvHost)
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    InfoRow("Uptime", if (dev != null) formatUptime(dev.up) else "–")
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    InfoRow(
                        "Clock",
                        if (dev?.clockSet == true) formatSod(dev.sod, ui.use24h) else "Not set"
                    )
                    Row(
                        Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(onClick = vm::syncClock, enabled = enabled) { Text("Sync clock") }
                        OutlinedButton(onClick = onOpenWifi) { Text("Wi-Fi settings") }
                    }
                }
            }
        }

        item {
            var draft by remember(ui.host) { mutableStateOf(ui.host) }
            HomeCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Controller address", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Phone and controller must be on the same router. Use the IP the controller prints on its Serial Monitor (for example 192.168.1.50); homezzz.local works on some phones.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri)
                    )
                    OutlinedButton(
                        onClick = { vm.setHost(draft) },
                        enabled = draft.trim() != ui.host
                    ) { Text("Save address") }
                }
            }
        }

        item {
            var server by remember(ui.serverHost) { mutableStateOf(ui.serverHost) }
            var pin by remember(ui.serverPin) { mutableStateOf(ui.serverPin) }
            HomeCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Assistant (optional)", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Only the Assistant tab needs your PC running Jarvis Home. Switches, schedules and the TV work without it. " +
                            "Use the address and PIN the PC shows when Jarvis Home starts, for example 192.168.0.100:8080.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = server,
                        onValueChange = { server = it },
                        singleLine = true,
                        label = { Text("PC address") },
                        modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri)
                    )
                    OutlinedTextField(
                        value = pin,
                        onValueChange = { pin = it },
                        singleLine = true,
                        label = { Text("PIN") },
                        modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { vm.setServer(server, pin) }) { Text("Save") }
                        OutlinedButton(onClick = { vm.setServer(server, pin); vm.testServer() }) { Text("Test") }
                    }
                }
            }
        }

        item {
            HomeCard(Modifier.fillMaxWidth()) {
                Row(
                    Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Restore after power cut", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Bring appliances back to their last state when the controller restarts. Off by default for safety.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    HomeSwitch(
                        checked = dev?.restore ?: false,
                        onCheckedChange = vm::setRestore,
                        enabled = enabled
                    )
                }
            }
        }

        // ------------------------------------------------ display
        item { SectionLabel("Display", Modifier.padding(top = 8.dp)) }
        item {
            HomeCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text("Theme", style = MaterialTheme.typography.titleMedium)
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        listOf("System", "Light", "Dark").forEachIndexed { i, label ->
                            SegmentedButton(
                                selected = ui.themeMode == i,
                                onClick = { vm.setTheme(i) },
                                shape = SegmentedButtonDefaults.itemShape(i, 3)
                            ) { Text(label) }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("24-hour clock", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        HomeSwitch(checked = ui.use24h, onCheckedChange = vm::set24h)
                    }
                }
            }
        }

        // ------------------------------------------------ activity
        item { SectionLabel("Recent activity", Modifier.padding(top = 8.dp)) }
        val log = dev?.log ?: emptyList()
        if (log.isEmpty()) {
            item {
                Text(
                    "Nothing yet. Switches, timers and schedules will show up here.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            item {
                HomeCard(Modifier.fillMaxWidth()) {
                    Column {
                        log.forEachIndexed { i, e ->
                            LogRow(e, names, dev?.up ?: 0L)
                            if (i < log.lastIndex) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                }
            }
            item {
                Text(
                    "History is kept on the controller and clears when it loses power.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        item {
            Text(
                "Homezzz 1.0",
                modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.outline
            )
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun LogRow(e: LogEntry, names: List<String>, nowUp: Long) {
    val what = when (e.relay) {
        255 -> if (e.on) "All appliances on" else "All appliances off"
        else -> "${names.getOrElse(e.relay) { "Appliance ${e.relay + 1}" }} ${if (e.on) "on" else "off"}"
    }
    val source = when (e.src) {
        1 -> "Timer"
        2 -> "Schedule"
        3 -> "Master switch"
        4 -> "Scene"
        else -> "App"
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(what, style = MaterialTheme.typography.bodyLarge)
            Text(source, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(
            formatAgo((nowUp - e.t).coerceAtLeast(0)),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

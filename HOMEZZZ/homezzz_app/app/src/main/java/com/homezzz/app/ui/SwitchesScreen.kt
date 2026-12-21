package com.homezzz.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.homezzz.app.MainViewModel
import com.homezzz.app.Relay
import com.homezzz.app.Scene
import com.homezzz.app.UiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SwitchesScreen(
    ui: UiState,
    vm: MainViewModel,
    padding: PaddingValues,
    onOpenWifi: () -> Unit
) {
    val dev = ui.device
    val relays = dev?.relays ?: List(6) { Relay(it, "Appliance ${it + 1}", false, 0, false) }
    val enabled = ui.connected && dev != null

    var sheetFor by remember { mutableStateOf<Int?>(null) }
    var showSaveScene by remember { mutableStateOf(false) }
    var sceneToDelete by remember { mutableStateOf<Scene?>(null) }

    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 20.dp,
            end = 20.dp,
            top = padding.calculateTopPadding() + 16.dp,
            bottom = padding.calculateBottomPadding() + 28.dp
        ),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column {
                HomezzzLogo()
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatusDot(
                        when {
                            ui.connected -> StatusGreen
                            ui.connecting -> StatusAmber
                            else -> MaterialTheme.colorScheme.outline
                        }
                    )
                    Text(
                        when {
                            ui.connected -> "Connected  ·  ${dev?.onCount ?: 0} of ${relays.size} on"
                            ui.connecting -> "Connecting…"
                            else -> "Not connected"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        if (!ui.connected && !ui.connecting) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                HomeCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            IconBubble(
                                Icons.Outlined.WifiOff,
                                MaterialTheme.colorScheme.onSurface,
                                MaterialTheme.colorScheme.surfaceVariant
                            )
                            Column {
                                Text("Controller not found", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "Connect your phone to your home Wi-Fi (the same router as the controller), then check the address in Settings.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = onOpenWifi) { Text("Wi-Fi settings") }
                            OutlinedButton(onClick = vm::retry) { Text("Retry") }
                        }
                    }
                }
            }
        }

        item(span = { GridItemSpan(maxLineSpan) }) {
            HomeCard(Modifier.fillMaxWidth().alpha(if (enabled) 1f else 0.5f)) {
                Row(
                    Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("All appliances", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "${dev?.onCount ?: 0} of ${relays.size} on",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { vm.master(false) }, enabled = enabled) { Text("All off") }
                        Button(onClick = { vm.master(true) }, enabled = enabled) { Text("All on") }
                    }
                }
            }
        }

        item(span = { GridItemSpan(maxLineSpan) }) {
            SectionLabel("Appliances", Modifier.padding(top = 8.dp))
        }

        items(relays, key = { it.id }) { r ->
            ApplianceTile(
                relay = r,
                icon = iconFor(ui.icons.getOrElse(r.id) { 4 }),
                enabled = enabled,
                onToggle = { vm.toggle(r.id, it) },
                onMore = { sheetFor = r.id }
            )
        }

        item(span = { GridItemSpan(maxLineSpan) }) {
            SectionLabel("Scenes", Modifier.padding(top = 8.dp))
        }

        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ui.scenes.forEach { sc ->
                        Pill(
                            text = sc.name,
                            onClick = { if (enabled) vm.applyScene(sc) },
                            onLongClick = { sceneToDelete = sc }
                        )
                    }
                    Pill(
                        text = "Save current",
                        icon = Icons.Outlined.Add,
                        onClick = { if (enabled) showSaveScene = true }
                    )
                }
                Text(
                    if (ui.scenes.isEmpty()) "Set your appliances how you like, then save them as a scene."
                    else "Tap to apply. Long-press to delete.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }

    // ---------------------------------------------------------------- sheets & dialogs

    sheetFor?.let { id ->
        relays.firstOrNull { it.id == id }?.let { relay ->
            ApplianceSheet(
                relay = relay,
                iconKey = ui.icons.getOrElse(id) { 4 },
                vm = vm,
                onDismiss = { sheetFor = null }
            )
        }
    }

    if (showSaveScene) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showSaveScene = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Save scene") },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { if (it.length <= 16) name = it },
                    singleLine = true,
                    label = { Text("Scene name") },
                    placeholder = { Text("Movie night") }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        vm.saveScene(name.trim())
                        showSaveScene = false
                    },
                    enabled = name.isNotBlank()
                ) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showSaveScene = false }) { Text("Cancel") } }
        )
    }

    sceneToDelete?.let { sc ->
        AlertDialog(
            onDismissRequest = { sceneToDelete = null },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Delete \"${sc.name}\"?") },
            confirmButton = {
                TextButton(onClick = {
                    vm.deleteScene(sc)
                    sceneToDelete = null
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { sceneToDelete = null }) { Text("Cancel") } }
        )
    }
}

// ------------------------------------------------------------------ tile

@Composable
private fun ApplianceTile(
    relay: Relay,
    icon: ImageVector,
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
    onMore: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val bg by animateColorAsState(if (relay.on) cs.primary else cs.surface, label = "tileBg")
    val fg by animateColorAsState(if (relay.on) cs.onPrimary else cs.onSurface, label = "tileFg")
    val sub = if (relay.on) cs.onPrimary.copy(alpha = 0.65f) else cs.onSurfaceVariant

    val status = when {
        relay.on && relay.left > 0 -> "On · off in ${formatLeft(relay.left)}"
        relay.on -> "On"
        relay.left > 0 -> "Off · on in ${formatLeft(relay.left)}"
        else -> "Off"
    }

    Surface(
        onClick = { onToggle(!relay.on) },
        enabled = enabled,
        shape = MaterialTheme.shapes.large,
        color = bg,
        contentColor = fg,
        border = if (relay.on) null else androidx.compose.foundation.BorderStroke(1.dp, cs.outlineVariant),
        modifier = Modifier.fillMaxWidth().heightIn(min = 156.dp).alpha(if (enabled) 1f else 0.5f)
    ) {
        Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 14.dp, bottom = 8.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconBubble(icon, fg, fg.copy(alpha = 0.12f))
                Box(Modifier.padding(end = 8.dp)) {
                    HomeSwitch(checked = relay.on, onCheckedChange = null, enabled = enabled, onDark = relay.on)
                }
            }
            Spacer(Modifier.weight(1f))
            Row(verticalAlignment = Alignment.Bottom) {
                Column(Modifier.weight(1f).padding(bottom = 8.dp)) {
                    Text(
                        relay.name,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        status,
                        style = MaterialTheme.typography.bodySmall,
                        color = sub,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = onMore, enabled = enabled, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Outlined.MoreHoriz, contentDescription = "Options", tint = sub)
                }
            }
        }
    }
}

// ------------------------------------------------------------------ appliance sheet

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ApplianceSheet(
    relay: Relay,
    iconKey: Int,
    vm: MainViewModel,
    onDismiss: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var name by remember(relay.id) { mutableStateOf(relay.name) }
    var toOn by remember { mutableStateOf(false) }
    var customMinutes by remember { mutableStateOf("") }

    fun start(minutes: Int) {
        vm.startTimer(relay.id, minutes * 60, toOn, apply = relay.on == toOn)
        onDismiss()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = state,
        containerColor = cs.surface
    ) {
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text("Appliance", style = MaterialTheme.typography.titleLarge)

            OutlinedTextField(
                value = name,
                onValueChange = { if (it.length <= 20) name = it },
                label = { Text("Name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                trailingIcon = {
                    TextButton(
                        onClick = { vm.rename(relay.id, name.trim()) },
                        enabled = name.isNotBlank() && name.trim() != relay.name
                    ) { Text("Save") }
                }
            )

            SectionLabel("Icon")
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                IconOptions.forEach { o ->
                    val sel = o.key == iconKey
                    Box(
                        Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(if (sel) cs.primary else cs.surfaceVariant)
                            .clickable { vm.setIcon(relay.id, o.key) },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            o.icon,
                            contentDescription = o.label,
                            tint = if (sel) cs.onPrimary else cs.onSurfaceVariant
                        )
                    }
                }
            }

            SectionLabel("Countdown timer")

            if (relay.left > 0) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Switches ${if (relay.toOn) "on" else "off"} in ${formatLeft(relay.left)}",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyLarge
                    )
                    OutlinedButton(onClick = { vm.cancelTimer(relay.id); onDismiss() }) { Text("Cancel timer") }
                }
            }

            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = !toOn,
                    onClick = { toOn = false },
                    shape = SegmentedButtonDefaults.itemShape(0, 2)
                ) { Text("Switch off after") }
                SegmentedButton(
                    selected = toOn,
                    onClick = { toOn = true },
                    shape = SegmentedButtonDefaults.itemShape(1, 2)
                ) { Text("Switch on after") }
            }

            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(5 to "5 min", 15 to "15 min", 30 to "30 min", 60 to "1 hour", 120 to "2 hours", 240 to "4 hours")
                    .forEach { (m, label) -> Pill(label, onClick = { start(m) }) }
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = customMinutes,
                    onValueChange = { v -> if (v.length <= 4 && v.all { it.isDigit() }) customMinutes = v },
                    label = { Text("Custom (minutes)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = { start(customMinutes.toInt().coerceIn(1, 1440)) },
                    enabled = customMinutes.toIntOrNull()?.let { it in 1..1440 } == true
                ) { Text("Start") }
            }
        }
    }
}

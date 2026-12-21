package com.homezzz.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TimeInput
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.unit.dp
import com.homezzz.app.MainViewModel
import com.homezzz.app.Schedule
import com.homezzz.app.ScheduleDraft
import com.homezzz.app.UiState

@Composable
fun AutomationScreen(ui: UiState, vm: MainViewModel, padding: PaddingValues) {
    val dev = ui.device
    val schedules = dev?.schedules ?: emptyList()
    val names = dev?.relays?.map { it.name } ?: List(6) { "Appliance ${it + 1}" }
    val enabled = ui.connected && dev != null

    var editing by remember { mutableStateOf<ScheduleDraft?>(null) }

    // next upcoming run, computed against the controller's clock
    val next = remember(schedules, dev?.sod, dev?.dow) {
        if (dev == null || !dev.clockSet) null else nextRun(schedules, dev.sod, dev.dow)
    }

    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 20.dp,
                end = 20.dp,
                top = padding.calculateTopPadding() + 16.dp,
                bottom = padding.calculateBottomPadding() + 96.dp
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Column {
                    Text(
                        "Automation",
                        style = MaterialTheme.typography.headlineLarge,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        if (dev?.clockSet == true) "Controller time  ·  ${formatSod(dev.sod, ui.use24h)}"
                        else if (ui.connected) "Syncing the controller clock…"
                        else "Connect to the controller to manage schedules",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            item {
                HomeCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        SectionLabel("Up next")
                        if (next != null) {
                            Text(
                                "${names.nameFor(next.first.relay)} ${if (next.first.on) "turns on" else "turns off"}",
                                style = MaterialTheme.typography.titleLarge
                            )
                            Text(
                                "${next.second}  ·  ${formatTime(next.first.hour, next.first.minute, ui.use24h)}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            Text("Nothing scheduled", style = MaterialTheme.typography.titleLarge)
                            Text(
                                "Add a schedule to switch appliances automatically.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            item { SectionLabel("Schedules  ·  ${schedules.size} of 10", Modifier.padding(top = 8.dp)) }

            if (schedules.isEmpty()) {
                item {
                    HomeCard(Modifier.fillMaxWidth()) {
                        Column(
                            Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                Icons.Outlined.Schedule, null,
                                tint = MaterialTheme.colorScheme.outline
                            )
                            Text(
                                "No schedules yet",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                "Lights on at sunset, fan off at midnight, pump every morning. Schedules run on the controller, so they work even when the app is closed.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            items(schedules, key = { it.slot }) { s ->
                ScheduleCard(
                    s = s,
                    target = names.nameFor(s.relay),
                    use24h = ui.use24h,
                    enabled = enabled,
                    onToggle = { vm.setScheduleEnabled(s, it) },
                    onEdit = {
                        editing = ScheduleDraft(s.slot, s.relay, s.hour, s.minute, s.on, s.days, s.enabled)
                    }
                )
            }
        }

        ExtendedFloatingActionButton(
            onClick = { if (enabled && schedules.size < 10) editing = ScheduleDraft() },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 20.dp, bottom = padding.calculateBottomPadding() + 20.dp)
                .alpha(if (enabled && schedules.size < 10) 1f else 0.5f),
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            icon = { Icon(Icons.Outlined.Add, null) },
            text = { Text("New schedule") }
        )
    }

    editing?.let { draft ->
        ScheduleSheet(
            draft = draft,
            names = names,
            use24h = ui.use24h,
            onDismiss = { editing = null },
            onSave = {
                vm.saveSchedule(it)
                editing = null
            },
            onDelete = draft.slot?.let { slot ->
                {
                    vm.deleteSchedule(slot)
                    editing = null
                }
            }
        )
    }
}

private fun List<String>.nameFor(relay: Int): String = if (relay in indices) this[relay] else "All appliances"

/** Finds the next enabled schedule after "now" (device clock). Returns schedule + readable day label. */
private fun nextRun(list: List<Schedule>, sod: Int, dow: Int): Pair<Schedule, String>? {
    var best: Pair<Schedule, String>? = null
    var bestMinutes = Int.MAX_VALUE
    val nowMin = sod / 60
    val dayNames = listOf("Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday")
    for (s in list) {
        if (!s.enabled) continue
        for (offset in 0..7) {
            val d = (dow + offset) % 7
            if ((s.days shr d) and 1 != 1) continue
            val at = s.hour * 60 + s.minute
            if (offset == 0 && at <= nowMin) continue
            val total = offset * 1440 + at - nowMin
            if (total < bestMinutes) {
                bestMinutes = total
                best = s to when (offset) {
                    0 -> "Today"
                    1 -> "Tomorrow"
                    else -> dayNames[d]
                }
            }
            break
        }
    }
    return best
}

@Composable
private fun ScheduleCard(
    s: Schedule,
    target: String,
    use24h: Boolean,
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
    onEdit: () -> Unit
) {
    HomeCard(
        Modifier.fillMaxWidth().alpha(if (s.enabled) 1f else 0.6f),
        onClick = if (enabled) onEdit else null
    ) {
        Row(
            Modifier.padding(start = 20.dp, end = 12.dp, top = 16.dp, bottom = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    formatTime(s.hour, s.minute, use24h),
                    style = MaterialTheme.typography.headlineMedium
                )
                Text(
                    "${if (s.on) "Turn on" else "Turn off"}  ·  $target",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                DayDots(s.days)
                Text(
                    daysLabel(s.days),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            HomeSwitch(checked = s.enabled, onCheckedChange = onToggle, enabled = enabled)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ScheduleSheet(
    draft: ScheduleDraft,
    names: List<String>,
    use24h: Boolean,
    onDismiss: () -> Unit,
    onSave: (ScheduleDraft) -> Unit,
    onDelete: (() -> Unit)?
) {
    val cs = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val time = rememberTimePickerState(draft.hour, draft.minute, is24Hour = use24h)
    var relay by remember { mutableStateOf(draft.relay) }
    var on by remember { mutableStateOf(draft.on) }
    var days by remember { mutableStateOf(draft.days) }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, containerColor = cs.surface) {
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                if (draft.slot == null) "New schedule" else "Edit schedule",
                style = MaterialTheme.typography.titleLarge
            )

            SectionLabel("Time")
            TimeInput(state = time)

            SectionLabel("Action")
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = on,
                    onClick = { on = true },
                    shape = SegmentedButtonDefaults.itemShape(0, 2)
                ) { Text("Turn on") }
                SegmentedButton(
                    selected = !on,
                    onClick = { on = false },
                    shape = SegmentedButtonDefaults.itemShape(1, 2)
                ) { Text("Turn off") }
            }

            SectionLabel("Appliance")
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                names.forEachIndexed { i, n -> Pill(n, onClick = { relay = i }, selected = relay == i) }
                Pill("All appliances", onClick = { relay = 6 }, selected = relay == 6)
            }

            SectionLabel("Repeat")
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                DayLetters.forEachIndexed { i, letter ->
                    val sel = (days shr i) and 1 == 1
                    androidx.compose.foundation.layout.Box(
                        Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(if (sel) cs.primary else cs.surfaceVariant)
                            .clickable { days = days xor (1 shl i) },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            letter,
                            style = MaterialTheme.typography.labelLarge,
                            color = if (sel) cs.onPrimary else cs.onSurfaceVariant
                        )
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("Every day", onClick = { days = EVERY_DAY }, selected = days == EVERY_DAY)
                Pill("Weekdays", onClick = { days = WEEKDAYS }, selected = days == WEEKDAYS)
                Pill("Weekends", onClick = { days = WEEKENDS }, selected = days == WEEKENDS)
            }

            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                if (onDelete != null) {
                    OutlinedButton(onClick = onDelete) {
                        Icon(Icons.Outlined.DeleteOutline, null)
                        Spacer(Modifier.padding(start = 6.dp))
                        Text("Delete")
                    }
                }
                Button(
                    onClick = {
                        onSave(
                            draft.copy(
                                relay = relay,
                                hour = time.hour,
                                minute = time.minute,
                                on = on,
                                days = if (days == 0) EVERY_DAY else days
                            )
                        )
                    },
                    modifier = Modifier.weight(1f)
                ) { Text("Save") }
            }
        }
    }
}

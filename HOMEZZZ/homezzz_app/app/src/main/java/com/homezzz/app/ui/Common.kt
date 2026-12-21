package com.homezzz.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AcUnit
import androidx.compose.material.icons.outlined.Air
import androidx.compose.material.icons.outlined.Kitchen
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.LocalFireDepartment
import androidx.compose.material.icons.outlined.Power
import androidx.compose.material.icons.outlined.Speaker
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale

// ------------------------------------------------------------------ icons

data class IconOption(val key: Int, val label: String, val icon: ImageVector)

val IconOptions = listOf(
    IconOption(0, "Light", Icons.Outlined.Lightbulb),
    IconOption(1, "Fan", Icons.Outlined.Air),
    IconOption(2, "TV", Icons.Outlined.Tv),
    IconOption(3, "AC", Icons.Outlined.AcUnit),
    IconOption(4, "Plug", Icons.Outlined.Power),
    IconOption(5, "Pump", Icons.Outlined.WaterDrop),
    IconOption(6, "Heater", Icons.Outlined.LocalFireDepartment),
    IconOption(7, "Speaker", Icons.Outlined.Speaker),
    IconOption(8, "Fridge", Icons.Outlined.Kitchen)
)

fun iconFor(key: Int): ImageVector = IconOptions.firstOrNull { it.key == key }?.icon ?: Icons.Outlined.Power

// ------------------------------------------------------------------ formatting

fun formatTime(hour: Int, minute: Int, use24h: Boolean): String =
    if (use24h) {
        String.format(Locale.US, "%02d:%02d", hour, minute)
    } else {
        val h = if (hour % 12 == 0) 12 else hour % 12
        String.format(Locale.US, "%d:%02d %s", h, minute, if (hour < 12) "AM" else "PM")
    }

fun formatSod(sod: Int, use24h: Boolean): String = formatTime(sod / 3600, (sod % 3600) / 60, use24h)

fun formatLeft(sec: Int): String {
    val h = sec / 3600
    val m = (sec % 3600) / 60
    val s = sec % 60
    return if (h > 0) "${h}h ${m.toString().padStart(2, '0')}m"
    else "$m:${s.toString().padStart(2, '0')}"
}

fun formatAgo(secs: Long): String = when {
    secs < 10 -> "just now"
    secs < 60 -> "${secs}s ago"
    secs < 3600 -> "${secs / 60} min ago"
    else -> "${secs / 3600} h ago"
}

fun formatUptime(secs: Long): String {
    val d = secs / 86400
    val h = (secs % 86400) / 3600
    val m = (secs % 3600) / 60
    return when {
        d > 0 -> "${d}d ${h}h"
        h > 0 -> "${h}h ${m}m"
        else -> "${m}m"
    }
}

val DayLetters = listOf("S", "M", "T", "W", "T", "F", "S")
private val DayNames = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")

const val WEEKDAYS = 0b0111110   // Mon..Fri
const val WEEKENDS = 0b1000001   // Sun, Sat
const val EVERY_DAY = 0x7F

fun daysLabel(mask: Int): String = when (mask and 0x7F) {
    EVERY_DAY -> "Every day"
    WEEKDAYS -> "Weekdays"
    WEEKENDS -> "Weekends"
    else -> DayNames.filterIndexed { i, _ -> (mask shr i) and 1 == 1 }.joinToString(", ")
}

// ------------------------------------------------------------------ small components

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text.uppercase(),
        modifier = modifier,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
fun HomeCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    if (onClick != null) {
        Surface(
            onClick = onClick,
            modifier = modifier,
            shape = MaterialTheme.shapes.large,
            color = cs.surface,
            border = BorderStroke(1.dp, cs.outlineVariant),
            content = content
        )
    } else {
        Surface(
            modifier = modifier,
            shape = MaterialTheme.shapes.large,
            color = cs.surface,
            border = BorderStroke(1.dp, cs.outlineVariant),
            content = content
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Pill(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    icon: ImageVector? = null,
    onLongClick: (() -> Unit)? = null
) {
    val cs = MaterialTheme.colorScheme
    val bg = if (selected) cs.primary else cs.surface
    val fg = if (selected) cs.onPrimary else cs.onSurface
    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(bg)
            .border(1.dp, if (selected) cs.primary else cs.outlineVariant, CircleShape)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (icon != null) Icon(icon, null, Modifier.size(16.dp), tint = fg)
        Text(text, style = MaterialTheme.typography.labelLarge, color = fg, maxLines = 1)
    }
}

@Composable
fun StatusDot(color: Color, modifier: Modifier = Modifier) {
    Box(modifier.size(8.dp).clip(CircleShape).background(color))
}

/** Seven small day circles (S M T W T F S). */
@Composable
fun DayDots(days: Int, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        DayLetters.forEachIndexed { i, letter ->
            val on = ((days shr i) and 1) == 1
            Box(
                Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(if (on) cs.primary else Color.Transparent),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    letter,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (on) cs.onPrimary else cs.outline
                )
            }
        }
    }
}

@Composable
fun HomeSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    enabled: Boolean = true,
    onDark: Boolean = false     // true when sitting on the filled (ink) tile
) {
    val cs = MaterialTheme.colorScheme
    val colors: SwitchColors = if (onDark) {
        SwitchDefaults.colors(
            checkedThumbColor = cs.primary,
            checkedTrackColor = cs.onPrimary,
            checkedBorderColor = Color.Transparent,
            uncheckedThumbColor = cs.outline,
            uncheckedTrackColor = cs.surfaceVariant,
            uncheckedBorderColor = Color.Transparent
        )
    } else {
        SwitchDefaults.colors(
            checkedThumbColor = cs.onPrimary,
            checkedTrackColor = cs.primary,
            checkedBorderColor = Color.Transparent,
            uncheckedThumbColor = cs.outline,
            uncheckedTrackColor = cs.surfaceVariant,
            uncheckedBorderColor = cs.outlineVariant
        )
    }
    Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled, colors = colors)
}

@Composable
fun ScreenHeader(title: String, subtitle: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(title, style = MaterialTheme.typography.headlineLarge, color = MaterialTheme.colorScheme.onBackground)
        Spacer(Modifier.width(0.dp))
        Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun IconBubble(icon: ImageVector, tint: Color, bubble: Color, size: Int = 40) {
    Box(
        Modifier.size(size.dp).clip(CircleShape).background(bubble),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, null, Modifier.size((size * 0.5f).dp), tint = tint)
    }
}

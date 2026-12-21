package com.homezzz.app

data class Relay(
    val id: Int,
    val name: String,
    val on: Boolean,
    val left: Int,        // seconds left on countdown, 0 = none
    val toOn: Boolean     // state the relay switches to when the countdown ends
)

data class Schedule(
    val slot: Int,
    val relay: Int,       // 0..5, 6 = all appliances
    val hour: Int,
    val minute: Int,
    val on: Boolean,      // action: true = turn on
    val days: Int,        // bit0 = Sunday ... bit6 = Saturday
    val enabled: Boolean
)

data class ScheduleDraft(
    val slot: Int? = null,
    val relay: Int = 0,
    val hour: Int = 18,
    val minute: Int = 0,
    val on: Boolean = true,
    val days: Int = 0x7F,
    val enabled: Boolean = true
)

data class LogEntry(
    val t: Long,          // device uptime (s) when it happened
    val relay: Int,       // 255 = several
    val on: Boolean,
    val src: Int          // 0 app, 1 timer, 2 schedule, 3 master, 4 scene
)

data class DeviceState(
    val up: Long,
    val clockSet: Boolean,
    val sod: Int,         // device seconds since midnight
    val dow: Int,
    val restore: Boolean,
    val relays: List<Relay>,
    val schedules: List<Schedule>,
    val log: List<LogEntry>
) {
    val onCount: Int get() = relays.count { it.on }
}

data class Scene(val name: String, val mask: Int)

package com.homezzz.app

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Calendar
import kotlin.math.abs

data class ChatMsg(val role: String, val text: String, val ok: Boolean = true, val id: Long = 0)   // role: user, assistant, tool, error

data class UiState(
    val device: DeviceState? = null,
    val connected: Boolean = false,
    val connecting: Boolean = true,
    val error: String? = null,
    val scenes: List<Scene> = emptyList(),
    val icons: List<Int> = emptyList(),
    val themeMode: Int = 0,
    val use24h: Boolean = false,
    val host: String = "",
    val tvHost: String = "",
    val tvConnected: Boolean = false,
    val tvBusy: Boolean = false,
    val tvVolume: Int? = null,
    val tvMuted: Boolean = false,
    val tvApps: List<TvItem> = emptyList(),
    val tvInputs: List<TvItem> = emptyList(),
    val serverHost: String = "",
    val serverPin: String = "",
    val chat: List<ChatMsg> = emptyList(),
    val chatBusy: Boolean = false
)

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val prefs = Prefs(app)
    private val tv = LgTv(prefs)
    private val jarvis = Jarvis(prefs)
    private var chatJob: Job? = null
    private var chatIds = 0L
    private val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    private val _ui = MutableStateFlow(
        UiState(
            scenes = prefs.scenes(),
            icons = List(6) { prefs.iconFor(it) },
            themeMode = prefs.themeMode,
            use24h = prefs.use24h,
            host = prefs.host,
            tvHost = prefs.tvHost,
            serverHost = prefs.serverHost,
            serverPin = prefs.serverPin
        )
    )
    val ui: StateFlow<UiState> = _ui.asStateFlow()

    init {
        Api.host = prefs.host
    }

    private var inflight = 0
    private var failures = 0

    // Keep a handle on the Wi-Fi network so requests go over the router Wi-Fi
    // and not mobile data (Android may prefer mobile data if the router has no internet).
    private val netCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            Api.network = network
        }

        override fun onLost(network: Network) {
            if (Api.network == network) Api.network = null
        }
    }

    init {
        try {
            val request = NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            cm.registerNetworkCallback(request, netCallback)
        } catch (_: Exception) {
        }
    }

    override fun onCleared() {
        tv.disconnect()
        try {
            cm.unregisterNetworkCallback(netCallback)
        } catch (_: Exception) {
        }
        super.onCleared()
    }

    // ---------------------------------------------------------------- polling

    /** Runs while the app is visible. Cancel it to stop polling. */
    suspend fun pollLoop() {
        while (true) {
            refresh()
            delay(if (_ui.value.connected) 2000 else 3000)
        }
    }

    suspend fun refresh() {
        if (inflight > 0) return
        try {
            val s = Api.call("/api/state")
            failures = 0
            _ui.update { it.copy(device = s, connected = true, connecting = false) }
            maybeSyncClock(s)
        } catch (e: Exception) {
            failures++
            if (failures >= 2) _ui.update { it.copy(connected = false, connecting = false) }
        }
    }

    fun retry() {
        viewModelScope.launch {
            _ui.update { it.copy(connecting = true) }
            failures = 1
            refresh()
        }
    }

    fun clearError() = _ui.update { it.copy(error = null) }

    // ---------------------------------------------------------------- commands

    private fun command(
        optimistic: (DeviceState) -> DeviceState = { it },
        call: suspend () -> DeviceState
    ) {
        viewModelScope.launch {
            inflight++
            _ui.update { s -> s.device?.let { s.copy(device = optimistic(it)) } ?: s }
            var failed = false
            try {
                val s = call()
                failures = 0
                _ui.update { it.copy(device = s, connected = true, connecting = false) }
            } catch (e: Exception) {
                failed = true
                _ui.update { it.copy(error = e.message ?: "Could not reach the controller") }
            } finally {
                inflight--
            }
            if (failed) refresh()
        }
    }

    private fun updateRelays(f: (Relay) -> Relay): (DeviceState) -> DeviceState =
        { d -> d.copy(relays = d.relays.map(f)) }

    fun toggle(id: Int, on: Boolean) = command(
        optimistic = updateRelays { if (it.id == id) it.copy(on = on, left = 0) else it }
    ) { Api.call("/api/relay", "id" to id, "state" to if (on) 1 else 0) }

    fun master(on: Boolean) = command(
        optimistic = updateRelays { it.copy(on = on, left = 0) }
    ) { Api.call("/api/master", "state" to if (on) 1 else 0) }

    fun applyScene(scene: Scene) = command(
        optimistic = updateRelays { it.copy(on = (scene.mask shr it.id) and 1 == 1, left = 0) }
    ) { Api.call("/api/set", "mask" to scene.mask) }

    fun rename(id: Int, name: String) = command {
        Api.call("/api/name", "id" to id, "name" to name)
    }

    fun startTimer(id: Int, seconds: Int, toOn: Boolean, apply: Boolean) = command {
        Api.call(
            "/api/timer",
            "id" to id, "sec" to seconds, "to" to if (toOn) 1 else 0, "apply" to if (apply) 1 else 0
        )
    }

    fun cancelTimer(id: Int) = command(
        optimistic = updateRelays { if (it.id == id) it.copy(left = 0) else it }
    ) { Api.call("/api/timer", "id" to id, "sec" to 0) }

    fun saveSchedule(d: ScheduleDraft) = command {
        val p = mutableListOf<Pair<String, Any>>(
            "relay" to d.relay,
            "h" to d.hour,
            "m" to d.minute,
            "on" to if (d.on) 1 else 0,
            "days" to d.days,
            "en" to if (d.enabled) 1 else 0
        )
        d.slot?.let { p.add("slot" to it) }
        Api.call("/api/schedule", *p.toTypedArray())
    }

    fun setScheduleEnabled(s: Schedule, enabled: Boolean) = saveSchedule(
        ScheduleDraft(s.slot, s.relay, s.hour, s.minute, s.on, s.days, enabled)
    )

    fun deleteSchedule(slot: Int) = command {
        Api.call("/api/schedule/delete", "slot" to slot)
    }

    fun setRestore(on: Boolean) = command(
        optimistic = { it.copy(restore = on) }
    ) { Api.call("/api/settings", "restore" to if (on) 1 else 0) }

    fun syncClock() = command { Api.call("/api/time", *clockParams()) }

    private fun clockParams(): Array<Pair<String, Any>> {
        val c = Calendar.getInstance()
        return arrayOf<Pair<String, Any>>(
            "h" to c.get(Calendar.HOUR_OF_DAY),
            "m" to c.get(Calendar.MINUTE),
            "s" to c.get(Calendar.SECOND),
            "dow" to (c.get(Calendar.DAY_OF_WEEK) - 1)   // Sunday = 0
        )
    }

    private fun maybeSyncClock(s: DeviceState) {
        if (inflight > 0) return
        val c = Calendar.getInstance()
        val phone = c.get(Calendar.HOUR_OF_DAY) * 3600 + c.get(Calendar.MINUTE) * 60 + c.get(Calendar.SECOND)
        val d = abs(phone - s.sod)
        val diff = minOf(d, 86400 - d)
        if (!s.clockSet || diff > 15) syncClock()
    }

    // ---------------------------------------------------------------- TV (direct, over the router)

    private fun tvCommand(showBusy: Boolean = false, block: suspend () -> Unit) {
        viewModelScope.launch {
            if (showBusy) _ui.update { it.copy(tvBusy = true) }
            try {
                block()
            } catch (e: TvException) {
                _ui.update { it.copy(error = e.message ?: "The TV didn't respond.") }
            } finally {
                _ui.update { it.copy(tvConnected = tv.connected, tvBusy = false) }
            }
        }
    }

    /** First time: the TV asks "Allow this device?" - choose Yes. */
    fun tvConnect() = tvCommand(showBusy = true) {
        tv.ensure()
        _ui.update { it.copy(tvVolume = null) }
        _ui.update { it.copy(tvVolume = tv.volume()) }
    }

    /** Reconnect quietly when the TV tab opens, but only if this phone has already been paired. */
    fun tvAuto() {
        if (prefs.tvHost.isNotEmpty() && prefs.tvKey.isNotEmpty() && !tv.connected && !_ui.value.tvBusy) tvConnect()
    }

    fun tvKey(name: String) = tvCommand { tv.button(name) }

    fun tvVolumeStep(up: Boolean) = tvCommand {
        val level = if (up) tv.volumeUp() else tv.volumeDown()
        _ui.update { it.copy(tvVolume = level ?: it.tvVolume) }
    }

    fun tvToggleMute() = tvCommand {
        val next = !_ui.value.tvMuted
        tv.setMute(next)
        _ui.update { it.copy(tvMuted = next) }
    }

    fun tvMedia(action: String) = tvCommand { tv.media(action) }

    fun tvPowerOff() = tvCommand {
        tv.powerOff()
        _ui.update { it.copy(tvVolume = null) }
    }

    fun tvPowerOn() = tvCommand(showBusy = true) {
        tv.wake()
        _ui.update { it.copy(error = "Wake signal sent. The TV takes 10 to 20 seconds to start, then tap Connect.") }
    }

    fun tvLaunch(id: String) = tvCommand { tv.launch(id) }
    fun tvSetInput(id: String) = tvCommand { tv.setInput(id) }

    fun tvLoadLists() = tvCommand(showBusy = true) {
        val apps = tv.apps()
        val inputs = try { tv.inputs() } catch (_: TvException) { emptyList() }
        _ui.update { it.copy(tvApps = apps, tvInputs = inputs) }
    }

    fun setTvHost(value: String) {
        val v = value.trim().removePrefix("http://").removePrefix("ws://").trimEnd('/')
        if (v != prefs.tvHost) {
            prefs.tvHost = v
            prefs.tvKey = ""          // a different TV needs a new pairing
            prefs.tvMacs = ""
            tv.disconnect()
        }
        _ui.update { it.copy(tvHost = v, tvConnected = false) }
    }

    // ---------------------------------------------------------------- AI chat (needs the PC server)

    fun setServer(host: String, pin: String) {
        prefs.serverHost = host.trim()
        prefs.serverPin = pin.trim()
        _ui.update { it.copy(serverHost = host.trim(), serverPin = pin.trim()) }
    }

    fun testServer() {
        viewModelScope.launch {
            val text = jarvis.test()
            _ui.update { it.copy(error = text) }
        }
    }

    fun sendChat(text: String) {
        val message = text.trim()
        if (message.isEmpty() || _ui.value.chatBusy) return
        _ui.update { it.copy(chat = it.chat + ChatMsg("user", message), chatBusy = true) }
        val history = _ui.value.chat
            .filter { (it.role == "user" || it.role == "assistant") && it.text.isNotBlank() }
            .map { it.role to it.text }
        chatJob = viewModelScope.launch {
            var assistantId = 0L          // id of the assistant bubble being filled; 0 = none yet
            try {
                jarvis.chat(history).collect { event ->
                    when (event) {
                        is ChatEvent.Token -> {
                            if (assistantId == 0L) assistantId = ++chatIds
                            val id = assistantId
                            _ui.update { s ->
                                val at = s.chat.indexOfLast { it.id == id }
                                val list = s.chat.toMutableList()
                                if (at < 0) list.add(ChatMsg("assistant", event.text, id = id))
                                else list[at] = list[at].copy(text = list[at].text + event.text)
                                s.copy(chat = list)
                            }
                        }
                        is ChatEvent.Tool -> {
                            assistantId = 0L
                            _ui.update { it.copy(chat = it.chat + ChatMsg("tool", event.text, event.ok)) }
                            refresh()       // show the switch change right away
                        }
                        is ChatEvent.Failure -> {
                            assistantId = 0L
                            _ui.update { it.copy(chat = it.chat + ChatMsg("error", event.message, false)) }
                        }
                    }
                }
            } finally {
                _ui.update { it.copy(chatBusy = false) }
            }
        }
    }

    fun stopChat() {
        chatJob?.cancel()
    }

    fun clearChat() {
        chatJob?.cancel()
        _ui.update { it.copy(chat = emptyList(), chatBusy = false) }
    }

    // ---------------------------------------------------------------- local prefs

    fun setIcon(relayId: Int, key: Int) {
        prefs.setIcon(relayId, key)
        _ui.update { s -> s.copy(icons = s.icons.mapIndexed { i, v -> if (i == relayId) key else v }) }
    }

    fun saveScene(name: String) {
        val mask = _ui.value.device?.relays?.fold(0) { acc, r -> if (r.on) acc or (1 shl r.id) else acc } ?: return
        val list = _ui.value.scenes.filter { it.name != name } + Scene(name, mask)
        prefs.saveScenes(list)
        _ui.update { it.copy(scenes = list) }
    }

    fun deleteScene(scene: Scene) {
        val list = _ui.value.scenes.filter { it != scene }
        prefs.saveScenes(list)
        _ui.update { it.copy(scenes = list) }
    }

    fun setTheme(mode: Int) {
        prefs.themeMode = mode
        _ui.update { it.copy(themeMode = mode) }
    }

    fun setHost(value: String) {
        val v = value.trim().removePrefix("http://").trimEnd('/').ifEmpty { "homezzz.local" }
        prefs.host = v
        Api.host = v
        _ui.update { it.copy(host = v, connecting = true) }
        retry()
    }

    fun set24h(v: Boolean) {
        prefs.use24h = v
        _ui.update { it.copy(use24h = v) }
    }
}

package com.homezzz.app

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager

class TvException(message: String) : Exception(message)

data class TvItem(val id: String, val title: String)

/**
 * LG webOS TV client (SSAP) that talks to the TV directly over your router.
 * Plain ws://TV:3000 first, then wss://TV:3001 for newer sets (self-signed certificate, LAN only).
 * The first connection makes the TV show "Allow this device?" - choose Yes.
 */
class LgTv(private val prefs: Prefs) {

    @Volatile var connected = false
        private set

    private var ws: WebSocket? = null
    private var input: WebSocket? = null
    private val pending = ConcurrentHashMap<String, CompletableDeferred<JSONObject>>()
    private val counter = AtomicInteger(1)
    private val lock = Mutex()

    // ------------------------------------------------------------ http clients
    private fun client(secure: Boolean): OkHttpClient {
        var b = OkHttpClient.Builder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .pingInterval(20, TimeUnit.SECONDS)
        Api.network?.let { b = b.socketFactory(it.socketFactory) }   // stay on Wi-Fi even without internet
        if (secure) {
            val trustAll = object : X509TrustManager {
                override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) {}
                override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {}
                override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
            }
            val ctx = SSLContext.getInstance("TLS")
            ctx.init(null, arrayOf(trustAll), SecureRandom())
            b = b.sslSocketFactory(ctx.socketFactory, trustAll).hostnameVerifier { _, _ -> true }
        }
        return b.build()
    }

    // ------------------------------------------------------------ connection
    private fun registerMessage(): JSONObject {
        val manifest = JSONObject()
            .put("manifestVersion", 1)
            .put("appVersion", "1.1")
            .put("permissions", JSONArray(PERMISSIONS))
        val payload = JSONObject()
            .put("forcePairing", false)
            .put("pairingType", "PROMPT")
            .put("manifest", manifest)
        if (prefs.tvKey.isNotEmpty()) payload.put("client-key", prefs.tvKey)
        return JSONObject().put("type", "register").put("id", "register_0").put("payload", payload)
    }

    /** Connects (or pairs) if needed. Safe to call before every command. */
    suspend fun ensure() {
        if (connected && ws != null) return
        lock.withLock {
            if (connected && ws != null) return
            connectLocked()
        }
    }

    private suspend fun connectLocked() {
        val host = prefs.tvHost.trim()
        if (host.isEmpty()) throw TvException("Enter your TV's IP address in Settings first.")
        closeSockets()
        val firstTime = prefs.tvKey.isEmpty()
        val waitMs = if (firstTime) 60_000L else 8_000L
        var last: TvException? = null
        for ((url, secure) in listOf("ws://$host:3000" to false, "wss://$host:3001" to true)) {
            try {
                attempt(url, secure, waitMs, firstTime)
                learnMacs()
                return
            } catch (e: TvException) {
                last = e
                closeSockets()
                if (e.message?.startsWith("Pairing") == true) throw e
            }
        }
        throw last ?: TvException("I can't reach the TV at $host.")
    }

    private suspend fun attempt(url: String, secure: Boolean, waitMs: Long, firstTime: Boolean) {
        val reg = CompletableDeferred<Unit>()
        var opened: WebSocket? = null
        val listener = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                webSocket.send(registerMessage().toString())
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                handle(text, reg)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                socketGone(webSocket, reg, "The TV closed the connection.")
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                socketGone(webSocket, reg, "Failed to connect to $url")
            }
        }
        opened = client(secure).newWebSocket(Request.Builder().url(url).build(), listener)
        ws = opened
        try {
            withTimeout(waitMs) { reg.await() }
        } catch (e: TimeoutCancellationException) {
            throw TvException(
                if (firstTime) "Pairing timed out. Watch the TV, choose Yes when it asks, then tap Connect again."
                else "The TV didn't answer at $url."
            )
        }
        connected = true
    }

    private fun handle(text: String, reg: CompletableDeferred<Unit>) {
        val json = try { JSONObject(text) } catch (_: Exception) { return }
        val type = json.optString("type")
        val id = json.optString("id")
        if (type == "registered") {
            val key = json.optJSONObject("payload")?.optString("client-key").orEmpty()
            if (key.isNotEmpty()) prefs.tvKey = key
            reg.complete(Unit)
            return
        }
        if (type == "error" && id == "register_0") {
            prefs.tvKey = ""
            reg.completeExceptionally(TvException("Pairing was declined. Tap Connect again and choose Yes on the TV."))
            return
        }
        pending.remove(id)?.complete(json)
    }

    private fun socketGone(socket: WebSocket, reg: CompletableDeferred<Unit>, why: String) {
        if (socket === ws) {
            connected = false
            ws = null
            input?.cancel()
            input = null
        }
        reg.completeExceptionally(TvException(why))
        if (socket === ws || ws == null) {
            pending.values.forEach { it.completeExceptionally(TvException("The TV closed the connection.")) }
            pending.clear()
        }
    }

    private fun closeSockets() {
        connected = false
        ws?.cancel()
        ws = null
        input?.cancel()
        input = null
        pending.values.forEach { it.completeExceptionally(TvException("The TV closed the connection.")) }
        pending.clear()
    }

    fun disconnect() = closeSockets()

    /** Run a command; if the TV dropped an earlier working connection, reconnect once and retry. */
    private suspend fun <T> retrying(block: suspend () -> T): T {
        val wasUp = connected
        return try {
            block()
        } catch (e: TvException) {
            if (!wasUp || connected) throw e
            block()
        }
    }

    // ------------------------------------------------------------ requests
    suspend fun request(uri: String, payload: JSONObject = JSONObject()): JSONObject {
        ensure()
        val socket = ws ?: throw TvException("Not connected to the TV.")
        val id = "r" + counter.getAndIncrement()
        val answer = CompletableDeferred<JSONObject>()
        pending[id] = answer
        val message = JSONObject().put("id", id).put("type", "request").put("uri", "ssap://$uri").put("payload", payload)
        if (!socket.send(message.toString())) {
            pending.remove(id)
            throw TvException("Couldn't send that to the TV.")
        }
        val reply = try {
            withTimeout(6_000) { answer.await() }
        } catch (e: TimeoutCancellationException) {
            pending.remove(id)
            throw TvException("The TV didn't answer.")
        }
        if (reply.optString("type") == "error") throw TvException(reply.optString("error", "The TV refused that."))
        val p = reply.optJSONObject("payload") ?: JSONObject()
        if (p.has("returnValue") && !p.optBoolean("returnValue", true)) {
            throw TvException(p.optString("errorText", "The TV refused that."))
        }
        return p
    }

    private suspend fun learnMacs() {
        try {
            val info = withTimeout(4_000) { request("com.webos.service.connectionmanager/getinfo") }
            val found = listOf("wired", "wifi").mapNotNull { info.optJSONObject(it)?.optString("macAddress") }
                .filter { it.matches(MAC_RE) }
                .map { it.lowercase().replace('-', ':') }
            val known = prefs.tvMacs.split(',').map { it.trim() }.filter { it.isNotEmpty() }
            val all = (known + found).distinct()
            if (all != known) prefs.tvMacs = all.joinToString(",")
        } catch (_: Exception) {
        }
    }

    // ------------------------------------------------------------ remote keys
    suspend fun button(name: String) = retrying {
        ensure()
        var socket = input
        if (socket == null) {
            val path = request("com.webos.service.networkinput/getPointerInputSocket").optString("socketPath")
            if (path.isEmpty()) throw TvException("The TV didn't open its remote channel.")
            socket = openInput(path)
        }
        if (!socket.send("type:button\nname:$name\n\n")) {
            input = null
            throw TvException("Couldn't send the key to the TV.")
        }
        Unit
    }

    private suspend fun openInput(path: String): WebSocket {
        val ready = CompletableDeferred<Unit>()
        lateinit var created: WebSocket
        val listener = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                ready.complete(Unit)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (input === webSocket) input = null
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (input === webSocket) input = null
                ready.completeExceptionally(TvException("Couldn't open the TV's remote channel."))
            }
        }
        created = client(path.startsWith("wss")).newWebSocket(Request.Builder().url(path).build(), listener)
        try {
            withTimeout(4_000) { ready.await() }
        } catch (e: TimeoutCancellationException) {
            created.cancel()
            throw TvException("The TV's remote channel didn't open.")
        }
        input = created
        return created
    }

    // ------------------------------------------------------------ actions
    suspend fun volumeUp(): Int? = retrying { request("audio/volumeUp"); volume() }
    suspend fun volumeDown(): Int? = retrying { request("audio/volumeDown"); volume() }

    suspend fun volume(): Int? = try {
        val p = request("audio/getVolume")
        val level = p.optJSONObject("volumeStatus")?.optInt("volume", -1) ?: p.optInt("volume", -1)
        if (level >= 0) level else null
    } catch (_: TvException) {
        null
    }

    suspend fun setMute(mute: Boolean) = retrying { request("audio/setMute", JSONObject().put("mute", mute)); Unit }
    suspend fun powerOff() = retrying { request("system/turnOff"); closeSockets() }
    suspend fun media(action: String) = retrying { request("media.controls/$action"); Unit }   // play pause stop rewind fastForward
    suspend fun channel(up: Boolean) = retrying { request(if (up) "tv/channelUp" else "tv/channelDown"); Unit }
    suspend fun toast(text: String) = retrying { request("system.notifications/createToast", JSONObject().put("message", text)); Unit }
    suspend fun launch(appId: String) = retrying { request("system.launcher/launch", JSONObject().put("id", appId)); Unit }
    suspend fun setInput(id: String) = retrying { request("tv/switchInput", JSONObject().put("inputId", id)); Unit }

    suspend fun apps(): List<TvItem> = retrying {
        val arr = request("com.webos.applicationManager/listLaunchPoints").optJSONArray("launchPoints") ?: JSONArray()
        List(arr.length()) { arr.getJSONObject(it) }
            .filter { it.optString("id").isNotEmpty() }
            .map { TvItem(it.getString("id"), it.optString("title", it.getString("id"))) }
            .sortedBy { it.title.lowercase() }
    }

    suspend fun inputs(): List<TvItem> = retrying {
        val arr = request("tv/getExternalInputList").optJSONArray("devices") ?: JSONArray()
        List(arr.length()) { arr.getJSONObject(it) }
            .filter { it.optString("id").isNotEmpty() }
            .map { TvItem(it.getString("id"), it.optString("label", it.getString("id"))) }
    }

    /** Wake-on-LAN. The TV needs "Turn on via Wi-Fi" (or "Mobile TV On") enabled in its settings. */
    suspend fun wake() = withContext(Dispatchers.IO) {
        val macs = prefs.tvMacs.split(',').map { it.trim() }.filter { it.matches(MAC_RE) }
        if (macs.isEmpty()) {
            throw TvException("I don't know the TV's MAC address yet. Connect once while the TV is on, or type it in Settings.")
        }
        val host = prefs.tvHost.trim()
        val targets = mutableListOf("255.255.255.255")
        Regex("""^(\d+\.\d+\.\d+)\.\d+$""").find(host)?.let { targets.add(it.groupValues[1] + ".255") }
        DatagramSocket().use { socket ->
            socket.broadcast = true
            Api.network?.let { try { it.bindSocket(socket) } catch (_: Exception) {} }
            for (mac in macs) {
                val bytes = mac.split(':', '-').map { it.toInt(16).toByte() }.toByteArray()
                val packet = ByteArray(6) { 0xFF.toByte() } + ByteArray(16 * 6) { bytes[it % 6] }
                for (target in targets) {
                    repeat(3) {
                        socket.send(DatagramPacket(packet, packet.size, InetAddress.getByName(target), 9))
                    }
                }
            }
        }
    }

    companion object {
        private val MAC_RE = Regex("^([0-9A-Fa-f]{2}[:-]){5}[0-9A-Fa-f]{2}$")

        private val PERMISSIONS = listOf(
            "APP_TO_APP", "CLOSE", "CONTROL_AUDIO", "CONTROL_DISPLAY", "CONTROL_INPUT_JOYSTICK",
            "CONTROL_INPUT_MEDIA_PLAYBACK", "CONTROL_INPUT_MEDIA_RECORDING", "CONTROL_INPUT_TEXT",
            "CONTROL_INPUT_TV", "CONTROL_MOUSE_AND_KEYBOARD", "CONTROL_POWER", "CONTROL_TV_SCREEN",
            "LAUNCH", "LAUNCH_WEBAPP", "READ_APP_STATUS", "READ_COUNTRY_INFO", "READ_CURRENT_CHANNEL",
            "READ_INPUT_DEVICE_LIST", "READ_INSTALLED_APPS", "READ_LGE_SDX", "READ_LGE_TV_INPUT_EVENTS",
            "READ_NETWORK_STATE", "READ_NOTIFICATIONS", "READ_POWER_STATE", "READ_RUNNING_APPS",
            "READ_SETTINGS", "READ_TV_CHANNEL_LIST", "READ_TV_CURRENT_TIME", "READ_UPDATE_INFO", "SEARCH",
            "TEST_OPEN", "TEST_PROTECTED", "TEST_SECURE", "UPDATE_FROM_REMOTE_APP",
            "WRITE_NOTIFICATION_ALERT", "WRITE_NOTIFICATION_TOAST", "WRITE_SETTINGS"
        )
    }
}

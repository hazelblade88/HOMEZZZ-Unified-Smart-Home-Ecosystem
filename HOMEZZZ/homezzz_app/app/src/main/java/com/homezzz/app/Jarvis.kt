package com.homezzz.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

sealed class ChatEvent {
    data class Token(val text: String) : ChatEvent()
    data class Tool(val text: String, val ok: Boolean) : ChatEvent()
    data class Failure(val message: String) : ChatEvent()
}

class ChatException(message: String) : Exception(message)

/**
 * Optional link to the Jarvis Home server on your PC. Only the AI chat uses it:
 * the PC runs the language model and then sets switches, timers and schedules on the controller.
 * Everything else in this app works without the PC.
 */
class Jarvis(private val prefs: Prefs) {

    private val cookies = ConcurrentHashMap<String, List<Cookie>>()
    private val jar = object : CookieJar {
        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            this@Jarvis.cookies[url.host] = cookies
        }

        override fun loadForRequest(url: HttpUrl): List<Cookie> = this@Jarvis.cookies[url.host] ?: emptyList()
    }

    private fun client(): OkHttpClient {
        var b = OkHttpClient.Builder()
            .cookieJar(jar)
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)      // the reply streams in
        Api.network?.let { b = b.socketFactory(it.socketFactory) }
        return b.build()
    }

    private fun base(): String {
        val h = prefs.serverHost.trim().removePrefix("http://").trimEnd('/')
        if (h.isEmpty()) {
            throw ChatException("AI chat needs your PC. Enter its address in Settings, for example 192.168.0.100:8080.")
        }
        return "http://$h"
    }

    private val json = "application/json".toMediaType()

    private fun login(client: OkHttpClient) {
        val body = JSONObject().put("pin", prefs.serverPin.trim()).toString().toRequestBody(json)
        client.newCall(Request.Builder().url(base() + "/api/login").post(body).build()).execute().use { r ->
            when {
                r.isSuccessful -> Unit
                r.code == 401 -> throw ChatException("That PIN is not right. Check it in Settings.")
                r.code == 429 -> throw ChatException("Too many wrong PINs. Wait a minute and try again.")
                else -> throw ChatException("The PC answered with error ${r.code}.")
            }
        }
    }

    private fun open(client: OkHttpClient, history: List<Pair<String, String>>, track: (okhttp3.Call) -> Unit): okhttp3.Response {
        val messages = JSONArray()
        history.takeLast(10).forEach { (role, text) ->
            messages.put(JSONObject().put("role", role).put("content", text.take(6000)))
        }
        val body = JSONObject().put("messages", messages).toString().toRequestBody(json)
        val call = client.newCall(Request.Builder().url(base() + "/api/chat").post(body).build())
        track(call)
        return call.execute()
    }

    /** history: list of (role, text) with role "user" or "assistant". The last entry is the new question. */
    fun chat(history: List<Pair<String, String>>): Flow<ChatEvent> = flow {
        val client = client()
        var call: okhttp3.Call? = null
        val job = currentCoroutineContext()[Job]
        val handle = job?.invokeOnCompletion { call?.cancel() }
        try {
            var response = try {
                open(client, history) { call = it }
            } catch (e: IOException) {
                throw ChatException("I can't reach your PC. Is Jarvis Home running, and is the phone on the same Wi-Fi?")
            }
            if (response.code == 401) {
                response.close()
                login(client)
                response = open(client, history) { call = it }
            }
            response.use { r ->
                if (!r.isSuccessful) throw ChatException("The PC answered with error ${r.code}.")
                val source = r.body?.source() ?: throw ChatException("The PC sent an empty answer.")
                while (!source.exhausted()) {
                    val line = source.readUtf8Line() ?: break
                    if (!line.startsWith("data:")) continue
                    val e = try { JSONObject(line.removePrefix("data:").trim()) } catch (_: Exception) { continue }
                    when (e.optString("type")) {
                        "token" -> emit(ChatEvent.Token(e.optString("text")))
                        "tool" -> emit(ChatEvent.Tool(e.optString("text"), e.optBoolean("ok")))
                        "error" -> emit(ChatEvent.Failure(e.optString("message", "Something went wrong.")))
                        "done" -> return@use
                    }
                }
            }
        } catch (e: ChatException) {
            emit(ChatEvent.Failure(e.message ?: "Chat failed."))
        } catch (e: IOException) {
            emit(ChatEvent.Failure("Lost contact with your PC."))
        } finally {
            handle?.dispose()
        }
    }.flowOn(Dispatchers.IO)

    /** Used by the Settings "Test" button. */
    suspend fun test(): String = withContext(Dispatchers.IO) {
        try {
            val c = client()
            login(c)
            "Connected to your PC."
        } catch (e: ChatException) {
            e.message ?: "Failed."
        } catch (e: IOException) {
            "I can't reach your PC at ${prefs.serverHost}."
        }
    }
}

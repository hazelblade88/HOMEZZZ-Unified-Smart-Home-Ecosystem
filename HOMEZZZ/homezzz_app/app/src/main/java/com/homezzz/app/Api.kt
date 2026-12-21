package com.homezzz.app

import android.net.Network
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Talks to the ESP8266 over the home router. Every call returns the full device state. */
object Api {
    /** Controller address, e.g. "192.168.1.50" or "homezzz.local". Set from Settings. */
    @Volatile
    var host: String = "homezzz.local"

    private fun base(): String {
        val h = host.trim().removePrefix("http://").trimEnd('/')
        return "http://$h"
    }

    /** The Wi-Fi network object, so traffic goes over Wi-Fi even if it has no internet. */
    @Volatile
    var network: Network? = null

    private fun open(url: URL): HttpURLConnection {
        val net = network
        return (if (net != null) net.openConnection(url) else url.openConnection()) as HttpURLConnection
    }

    suspend fun call(path: String, vararg params: Pair<String, Any>): DeviceState =
        withContext(Dispatchers.IO) {
            val query = params.joinToString("&") { (k, v) ->
                "$k=" + URLEncoder.encode(v.toString(), "UTF-8")
            }
            val url = URL(base() + path + if (query.isEmpty()) "" else "?$query")
            val conn = open(url)
            try {
                conn.connectTimeout = 2000
                conn.readTimeout = 3000
                conn.requestMethod = "GET"
                conn.useCaches = false
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val body = stream?.bufferedReader()?.use { it.readText() } ?: ""
                if (code !in 200..299) {
                    val msg = try {
                        JSONObject(body).optString("error", "Error $code")
                    } catch (e: Exception) {
                        "Error $code"
                    }
                    throw IOException(msg)
                }
                parse(body)
            } finally {
                conn.disconnect()
            }
        }

    private fun parse(body: String): DeviceState {
        val j = JSONObject(body)
        val clock = j.getJSONObject("clock")

        val rArr = j.getJSONArray("relays")
        val relays = List(rArr.length()) { i ->
            val o = rArr.getJSONObject(i)
            Relay(
                id = o.getInt("id"),
                name = o.getString("name"),
                on = o.getBoolean("on"),
                left = o.getInt("left"),
                toOn = o.getBoolean("to")
            )
        }

        val sArr = j.getJSONArray("schedules")
        val schedules = List(sArr.length()) { i ->
            val o = sArr.getJSONObject(i)
            Schedule(
                slot = o.getInt("slot"),
                relay = o.getInt("relay"),
                hour = o.getInt("h"),
                minute = o.getInt("m"),
                on = o.getBoolean("on"),
                days = o.getInt("days"),
                enabled = o.getBoolean("en")
            )
        }.sortedWith(compareBy({ it.hour }, { it.minute }))

        val lArr = j.getJSONArray("log")
        val log = List(lArr.length()) { i ->
            val o = lArr.getJSONObject(i)
            LogEntry(
                t = o.getLong("t"),
                relay = o.getInt("r"),
                on = o.getBoolean("on"),
                src = o.getInt("src")
            )
        }

        return DeviceState(
            up = j.getLong("up"),
            clockSet = clock.getBoolean("set"),
            sod = clock.getInt("sod"),
            dow = clock.getInt("dow"),
            restore = j.getBoolean("restore"),
            relays = relays,
            schedules = schedules,
            log = log
        )
    }
}

package com.homezzz.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Small local settings: theme, 24h clock, appliance icons and scenes. */
class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("homezzz", Context.MODE_PRIVATE)

    // 0 = follow system, 1 = light, 2 = dark
    var themeMode: Int
        get() = sp.getInt("theme", 0)
        set(v) = sp.edit().putInt("theme", v).apply()

    var use24h: Boolean
        get() = sp.getBoolean("use24h", false)
        set(v) = sp.edit().putBoolean("use24h", v).apply()

    /** Address of the controller on the router network (IP is the most reliable). */
    var host: String
        get() = sp.getString("host", "homezzz.local") ?: "homezzz.local"
        set(v) = sp.edit().putString("host", v).apply()

    /** LG TV on the router network. */
    var tvHost: String
        get() = sp.getString("tvHost", "") ?: ""
        set(v) = sp.edit().putString("tvHost", v).apply()

    var tvKey: String
        get() = sp.getString("tvKey", "") ?: ""
        set(v) = sp.edit().putString("tvKey", v).apply()

    /** Comma separated MAC addresses, used to wake the TV. */
    var tvMacs: String
        get() = sp.getString("tvMacs", "") ?: ""
        set(v) = sp.edit().putString("tvMacs", v).apply()

    /** Optional Jarvis Home PC server (only the AI chat needs it), e.g. 192.168.0.100:8080. */
    var serverHost: String
        get() = sp.getString("serverHost", "") ?: ""
        set(v) = sp.edit().putString("serverHost", v).apply()

    var serverPin: String
        get() = sp.getString("serverPin", "") ?: ""
        set(v) = sp.edit().putString("serverPin", v).apply()

    fun iconFor(relayId: Int): Int = sp.getInt("icon_$relayId", DEFAULT_ICONS.getOrElse(relayId) { 4 })

    fun setIcon(relayId: Int, key: Int) = sp.edit().putInt("icon_$relayId", key).apply()

    fun scenes(): List<Scene> {
        val raw = sp.getString("scenes", null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            List(arr.length()) { i ->
                val o = arr.getJSONObject(i)
                Scene(o.getString("n"), o.getInt("m"))
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun saveScenes(list: List<Scene>) {
        val arr = JSONArray()
        list.forEach { arr.put(JSONObject().put("n", it.name).put("m", it.mask)) }
        sp.edit().putString("scenes", arr.toString()).apply()
    }

    companion object {
        // light, fan, light, tv, plug, ac
        val DEFAULT_ICONS = listOf(0, 1, 0, 2, 4, 3)
    }
}

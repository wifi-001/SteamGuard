package com.dsh.steamguard

import android.content.Context
import org.json.JSONObject

data class PriceUiState(
    val price: String? = null,
    val loading: Boolean = false,
    val failed: Boolean = false
)

data class PriceRequest(
    val key: String,
    val appId: Int,
    val marketHashName: String
)

class MarketPriceCache(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val entries = HashMap<String, Entry>()

    private data class Entry(val price: String?, val fetchedAt: Long)

    init {
        load()
    }

    fun getFreshPrice(key: String, now: Long = System.currentTimeMillis()): String? {
        val entry = entries[key] ?: return null
        if (now - entry.fetchedAt > TTL_MS) {
            entries.remove(key)
            save()
            return null
        }
        return entry.price
    }

    fun shouldRequest(key: String, now: Long = System.currentTimeMillis()): Boolean {
        val entry = entries[key] ?: return true
        val age = now - entry.fetchedAt
        if (age > TTL_MS) {
            entries.remove(key)
            save()
            return true
        }
        if (entry.price == null) return age >= FAILURE_TTL_MS
        return false
    }

    fun putPrice(key: String, price: String, now: Long = System.currentTimeMillis()) {
        entries[key] = Entry(price, now)
        pruneAndSave(now)
    }

    fun putFailure(key: String, now: Long = System.currentTimeMillis()) {
        entries[key] = Entry(null, now)
        pruneAndSave(now)
    }

    fun pruneExpired(now: Long = System.currentTimeMillis()) {
        val removed = entries.entries.removeAll { now - it.value.fetchedAt > TTL_MS }
        if (removed) save()
    }

    private fun pruneAndSave(now: Long) {
        entries.entries.removeAll { now - it.value.fetchedAt > TTL_MS }
        save()
    }

    private fun load() {
        val raw = prefs.getString(KEY, null) ?: return
        val json = runCatching { JSONObject(raw) }.getOrNull() ?: return
        val now = System.currentTimeMillis()
        var changed = false
        val keys = json.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val obj = json.optJSONObject(key) ?: continue
            val price = obj.optString("p", "").takeIf { it.isNotEmpty() }
            val fetchedAt = obj.optLong("t", 0L)
            if (fetchedAt <= 0L || now - fetchedAt > TTL_MS) {
                changed = true
                continue
            }
            entries[key] = Entry(price, fetchedAt)
        }
        if (changed) save()
    }

    private fun save() {
        val json = JSONObject()
        for ((key, entry) in entries) {
            json.put(key, JSONObject().put("p", entry.price ?: "").put("t", entry.fetchedAt))
        }
        prefs.edit().putString(KEY, json.toString()).apply()
    }

    companion object {
        const val TTL_MS = 6L * 60L * 60L * 1000L
        const val FAILURE_TTL_MS = 5L * 60L * 1000L
        private const val PREFS = "steam_guard_prices"
        private const val KEY = "entries_v1"
    }
}

object MarketPriceParser {
    fun parseLowestPrice(body: String): String? {
        val json = runCatching { JSONObject(body) }.getOrNull() ?: return null
        if (!json.optBoolean("success", false)) return null
        return json.optString("lowest_price", "").trim().ifBlank { null }
    }
}

fun inventoryPriceKey(appId: Int, marketHashName: String): String =
    "$appId|${marketHashName.trim()}"

package com.dsh.steamguard

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class Vault(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun getKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        val spec = KeyGenParameterSpec.Builder(
            ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    private fun encrypt(plain: String): String? = runCatching {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getKey())
        val data = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        Base64.getEncoder().encodeToString(cipher.iv) + ":" +
            Base64.getEncoder().encodeToString(data)
    }.getOrNull()

    private fun decrypt(blob: String): String? = runCatching {
            val parts = blob.split(":", limit = 2)
            val iv = Base64.getDecoder().decode(parts[0])
            val data = Base64.getDecoder().decode(parts[1])
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, getKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(data), Charsets.UTF_8)
    }.getOrNull()

    fun load(): List<String> {
        val blob = prefs.getString(KEY_VAULT, null) ?: return emptyList()
        return runCatching {
            val json = decrypt(blob) ?: return emptyList()
            val arr = JSONArray(json)
            List(arr.length()) { arr.getString(it) }
        }.getOrElse { emptyList() }
    }

    fun save(rawFiles: List<String>): Boolean {
        return runCatching {
            val arr = JSONArray()
            rawFiles.forEach { arr.put(it) }
            val blob = encrypt(arr.toString()) ?: return false
            prefs.edit().putString(KEY_VAULT, blob).commit()
        }.getOrDefault(false)
    }

    // 合并涉及临时账号键迁移，账号、密码索引、选中项必须一起提交。
    fun saveMerged(accounts: List<Account>, passwords: Map<String, String>?, selected: String): Boolean =
        runCatching {
            val files = JSONArray().apply { accounts.forEach { put(it.raw) } }
            val edit = prefs.edit().putString(KEY_VAULT, encrypt(files.toString()) ?: return false)
            if (passwords != null) {
                val values = JSONObject().apply { passwords.forEach { (key, value) -> put(key, value) } }
                edit.putString(KEY_PASSWORDS, encrypt(values.toString()) ?: return false)
            }
            edit.putString(KEY_LAST, selected).commit()
        }.getOrDefault(false)

    fun shouldReviewDuplicates() = !prefs.getBoolean("duplicate_review_v1", false)

    fun markDuplicateReviewShown() {
        prefs.edit().putBoolean("duplicate_review_v1", true).apply()
    }

    fun loadPasswords(): Map<String, String> {
        val blob = prefs.getString(KEY_PASSWORDS, null) ?: return emptyMap()
        return runCatching {
            val json = decrypt(blob) ?: return emptyMap()
            val o = JSONObject(json)
            val result = HashMap<String, String>()
            o.keys().forEach { k ->
                val v = o.optString(k, "")
                if (v.isNotEmpty()) result[k] = v
            }
            result
        }.getOrElse { emptyMap() }
    }

    fun savePasswords(passwords: Map<String, String>): Boolean {
        return runCatching {
            val o = JSONObject()
            passwords.forEach { (k, v) -> o.put(k, v) }
            val blob = encrypt(o.toString()) ?: return false
            prefs.edit().putString(KEY_PASSWORDS, blob).commit()
        }.getOrDefault(false)
    }

    fun loadAccountInfo(): String? {
        val blob = prefs.getString(KEY_ACCOUNT_INFO, null) ?: return null
        return runCatching { decrypt(blob) }.getOrNull()
    }

    fun saveAccountInfo(json: String): Boolean {
        return runCatching {
            val blob = encrypt(json) ?: return false
            prefs.edit().putString(KEY_ACCOUNT_INFO, blob).commit()
        }.getOrDefault(false)
    }

    fun loadMarketFavorites(): String? {
        val blob = prefs.getString(KEY_MARKET_FAVORITES, null) ?: return null
        return runCatching { decrypt(blob) }.getOrNull()
    }

    fun saveMarketFavorites(json: String): Boolean {
        return runCatching {
            val blob = encrypt(json) ?: return false
            prefs.edit().putString(KEY_MARKET_FAVORITES, blob).commit()
        }.getOrDefault(false)
    }

    fun loadMarketFavoriteQuotes(): String? {
        val blob = prefs.getString(KEY_MARKET_FAVORITE_QUOTES, null) ?: return null
        return runCatching { decrypt(blob) }.getOrNull()
    }

    fun saveMarketFavoriteQuotes(json: String): Boolean {
        return runCatching {
            val blob = encrypt(json) ?: return false
            prefs.edit().putString(KEY_MARKET_FAVORITE_QUOTES, blob).commit()
        }.getOrDefault(false)
    }

    fun pendingSales(): String? = prefs.getString("pending_sales", null)?.let(::decrypt)

    fun savePendingSales(json: String): Boolean {
        val blob = encrypt(json) ?: return false
        prefs.edit().putString("pending_sales", blob).apply()
        return true
    }

    fun loadLastKey(): String? = prefs.getString(KEY_LAST, null)

    fun saveLastKey(key: String?) {
        prefs.edit().putString(KEY_LAST, key).apply()
    }

    companion object {
        private const val PREFS = "steam_guard_vault"
        private const val ALIAS = "steam_guard_vault_key"
        private const val KEY_VAULT = "vault_blob"
        private const val KEY_PASSWORDS = "passwords_blob"
        private const val KEY_ACCOUNT_INFO = "account_info_blob"
        private const val KEY_MARKET_FAVORITES = "market_favorites_blob"
        private const val KEY_MARKET_FAVORITE_QUOTES = "market_favorite_quotes_blob"
        private const val KEY_LAST = "last_account_key"
    }
}

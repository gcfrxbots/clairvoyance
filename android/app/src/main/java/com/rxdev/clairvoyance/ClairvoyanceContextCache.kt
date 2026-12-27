package com.rxdev.clairvoyance

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class CachedTextEntry(
    val dateMs: Long,
    val senderKey: String,
    val formatted: String,
    val fromSavedContact: Boolean,
    val isSent: Boolean,
)

@Serializable
data class SmsContextCache(
    val entries: List<CachedTextEntry> = emptyList(),
    val lastSmsDateMs: Long = 0L,
    val lastMmsDateSec: Long = 0L,
    val lastFullIndexMs: Long = 0L,
)

@Serializable
data class GmailContextCache(
    val snippets: List<String> = emptyList(),
    val lastFetchMs: Long = 0L,
)

/**
 * Private AES-256-GCM encrypted cache for recent SMS/MMS and Gmail snippets.
 * Stored strictly inside Clairvoyance's app-private sandbox with zero exported
 * providers or external app access.
 */
class ClairvoyanceContextCache(context: Context) {
    private val appContext = context.applicationContext
    private val json = Json { ignoreUnknownKeys = true }

    private val secretStore = KeystoreSecretStore(
        context = appContext,
        prefsName = CACHE_PREFS_NAME,
        keyAlias = CACHE_KEY_ALIAS,
    )

    fun loadSmsCache(): SmsContextCache {
        val raw = secretStore.getString(KEY_SMS_CACHE, null) ?: return SmsContextCache()
        return runCatching { json.decodeFromString<SmsContextCache>(raw) }.getOrDefault(SmsContextCache())
    }

    fun saveSmsCache(cache: SmsContextCache) {
        runCatching { secretStore.putString(KEY_SMS_CACHE, json.encodeToString(cache)) }
    }

    fun clearSmsCache() {
        secretStore.remove(KEY_SMS_CACHE)
    }

    fun loadGmailCache(): GmailContextCache {
        val raw = secretStore.getString(KEY_GMAIL_CACHE, null) ?: return GmailContextCache()
        return runCatching { json.decodeFromString<GmailContextCache>(raw) }.getOrDefault(GmailContextCache())
    }

    fun saveGmailCache(cache: GmailContextCache) {
        runCatching { secretStore.putString(KEY_GMAIL_CACHE, json.encodeToString(cache)) }
    }

    fun clearGmailCache() {
        secretStore.remove(KEY_GMAIL_CACHE)
    }

    fun clearAll() {
        secretStore.clear()
    }

    companion object {
        private const val CACHE_PREFS_NAME = "clairvoyance_context_cache_v2"
        private const val CACHE_KEY_ALIAS = "clairvoyance_context_aes_gcm_key"
        private const val KEY_SMS_CACHE = "sms_cache_json"
        private const val KEY_GMAIL_CACHE = "gmail_cache_json"
        const val SMS_FULL_REFRESH_TTL_MS = 24L * 60L * 60L * 1000L
        const val GMAIL_CACHE_TTL_MS = 10L * 60L * 1000L
    }
}

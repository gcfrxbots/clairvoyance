package com.rxdev.clairvoyance

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Signature-protected ContentProvider exposing Clairvoyance's cached SMS/Gmail snippets,
 * open quests, home location, and optional fallback Gemini key to RxDev Core's Obelisk module.
 * Protected by com.rxdev.clairvoyance.permission.SYNC_SETTINGS (signature).
 */
class ClairvoyanceContextProvider : ContentProvider() {

    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        if (method != METHOD_GET_CONTEXT) return null
        val ctx = context?.applicationContext ?: return null
        val app = ctx as? ClairvoyanceApp
        val store = app?.store ?: ClairvoyanceStore(ctx)
        val cache = ClairvoyanceContextCache(ctx)
        val allowRefresh = extras?.getBoolean(EXTRA_ALLOW_REFRESH, false) == true

        val st = store.load()
        val gmailCache = cache.loadGmailCache()
        val smsCache = cache.loadSmsCache()

        val refreshedGmail: List<String>? = if (
            allowRefresh &&
            app != null &&
            st.gmailContextEnabled &&
            (gmailCache.snippets.isEmpty() || System.currentTimeMillis() - gmailCache.lastFetchMs > ClairvoyanceContextCache.GMAIL_CACHE_TTL_MS)
        ) {
            runBlocking {
                withTimeoutOrNull(2_500L) {
                    app.repository.getCachedGmailSnippetsForObelisk()
                }
            }
        } else {
            null
        }

        val gmailList = ArrayList(refreshedGmail ?: gmailCache.snippets)
        val smsList = ArrayList(smsCache.entries.map { it.formatted })
        val activeQuests = ArrayList<String>()
        val repoQuests = app?.repository?.uiState?.value?.quests.orEmpty()
        for (q in repoQuests) {
            if (q.completed || q.deleted) continue
            val locSuffix = q.location?.label?.takeIf { it.isNotBlank() }?.let { " @ $it" }.orEmpty()
            activeQuests.add("${q.title} (${q.dueLabel}$locSuffix)")
            if (activeQuests.size >= 25) break
        }

        return Bundle().apply {
            putStringArrayList(KEY_GMAIL_SNIPPETS, gmailList)
            putStringArrayList(KEY_SMS_SNIPPETS, smsList)
            putStringArrayList(KEY_ACTIVE_QUESTS, activeQuests)
            store.getToken(ClairvoyanceStore.TOKEN_GEMINI)?.takeIf { it.isNotBlank() }?.let {
                putString(KEY_GEMINI_API_KEY, it)
            }
            st.homeLocation?.let { home ->
                putString(KEY_HOME_LABEL, home.label)
                putDouble(KEY_HOME_LAT, home.lat)
                putDouble(KEY_HOME_LON, home.lon)
            }
        }
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? = null

    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = 0

    companion object {
        const val AUTHORITY = "com.rxdev.clairvoyance.context"
        const val METHOD_GET_CONTEXT = "get_context"
        const val EXTRA_ALLOW_REFRESH = "allow_refresh"
        const val KEY_GMAIL_SNIPPETS = "gmail_snippets"
        const val KEY_SMS_SNIPPETS = "sms_snippets"
        const val KEY_ACTIVE_QUESTS = "active_quests"
        const val KEY_GEMINI_API_KEY = "gemini_api_key"
        const val KEY_HOME_LABEL = "home_label"
        const val KEY_HOME_LAT = "home_lat"
        const val KEY_HOME_LON = "home_lon"
    }
}

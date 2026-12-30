package de.kjltowinkler.msapp.data.storage

import android.content.Context
import android.content.SharedPreferences
import de.kjltowinkler.msapp.util.AppContextProvider
import java.util.concurrent.ConcurrentHashMap

actual object PlatformStorage {
    private const val PREFS_NAME = "merianschule_prefs"

    @Volatile
    private var forceInMemoryForTests: Boolean = false

    @Volatile
    private var cachedPrefs: SharedPreferences? = null

    private val inMemoryStore = ConcurrentHashMap<String, String>()

    /**
     * Aktiviert oder deaktiviert einen isolierten In-Memory-Speicher für JVM-/Android-Host-Tests.
     */
    internal fun setInMemoryForTests(enabled: Boolean, clearExisting: Boolean = true) {
        forceInMemoryForTests = enabled
        if (clearExisting) inMemoryStore.clear()
    }

    private fun resolvePrefs(): SharedPreferences? {
        if (forceInMemoryForTests) return null
        cachedPrefs?.let { return it }
        return runCatching {
            AppContextProvider.context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        }.getOrNull()?.also { cachedPrefs = it }
    }

    actual fun getString(key: String): String? {
        val prefs = resolvePrefs() ?: return inMemoryStore[key]
        return runCatching { prefs.getString(key, null) }.getOrNull()
    }

    actual fun setString(key: String, value: String?) {
        val prefs = resolvePrefs()
        if (prefs == null) {
            if (value == null) inMemoryStore.remove(key) else inMemoryStore[key] = value
            return
        }
        runCatching {
            if (value == null) {
                prefs.edit().remove(key).apply()
            } else {
                prefs.edit().putString(key, value).apply()
            }
        }
    }

    actual fun remove(key: String) {
        val prefs = resolvePrefs()
        if (prefs == null) {
            inMemoryStore.remove(key)
            return
        }
        runCatching { prefs.edit().remove(key).apply() }
    }

    actual fun clear() {
        val prefs = resolvePrefs()
        if (prefs == null) {
            inMemoryStore.clear()
            return
        }
        runCatching { prefs.edit().clear().apply() }
    }
}

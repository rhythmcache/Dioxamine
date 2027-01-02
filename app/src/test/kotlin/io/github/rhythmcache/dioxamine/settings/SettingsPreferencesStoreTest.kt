package io.github.rhythmcache.dioxamine.settings

import android.content.SharedPreferences
import io.github.rhythmcache.dioxamine.core.AppTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsPreferencesStoreTest {

    private class InMemoryPrefs : SharedPreferences {
        private val data = mutableMapOf<String, Any?>()
        private val listeners = mutableSetOf<SharedPreferences.OnSharedPreferenceChangeListener>()

        override fun getAll(): MutableMap<String, *> = data.toMutableMap()
        override fun getString(key: String?, defValue: String?): String? = data[key] as? String ?: defValue
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? = defValues
        override fun getInt(key: String?, defValue: Int): Int = data[key] as? Int ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = data[key] as? Long ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = data[key] as? Float ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = data[key] as? Boolean ?: defValue
        override fun contains(key: String?): Boolean = data.containsKey(key)

        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val pending = mutableMapOf<String, Any?>()
            private var clearAll = false

            override fun putString(key: String?, value: String?) = apply { if (key != null) pending[key] = value }
            override fun putStringSet(key: String?, values: MutableSet<String>?) = apply { if (key != null) pending[key] = values }
            override fun putInt(key: String?, value: Int) = apply { if (key != null) pending[key] = value }
            override fun putLong(key: String?, value: Long) = apply { if (key != null) pending[key] = value }
            override fun putFloat(key: String?, value: Float) = apply { if (key != null) pending[key] = value }
            override fun putBoolean(key: String?, value: Boolean) = apply { if (key != null) pending[key] = value }
            override fun remove(key: String?) = apply { if (key != null) pending[key] = null }
            override fun clear() = apply { clearAll = true }
            override fun commit(): Boolean {
                apply()
                return true
            }

            override fun apply() {
                if (clearAll) data.clear()
                val changed = pending.keys.toList()
                for ((k, v) in pending) {
                    if (v == null) data.remove(k) else data[k] = v
                }
                for (l in listeners.toList()) {
                    for (k in changed) {
                        l.onSharedPreferenceChanged(this@InMemoryPrefs, k)
                    }
                }
            }
        }

        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {
            if (listener != null) listeners.add(listener)
        }

        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {
            if (listener != null) listeners.remove(listener)
        }
    }

    @Test
    fun readsDefaultsSynchronously_andEmitsUpdatesOnWrite() {
        val prefs = InMemoryPrefs()
        val store = SettingsPreferencesStore(prefs)

        assertEquals(AppTheme.SYSTEM, store.state.value.themeMode)
        assertFalse(store.state.value.useMonet)
        assertTrue(store.state.value.loggingEnabled)
        assertTrue(store.state.value.detectLocalhost)

        store.setThemeMode(AppTheme.DARK)
        store.setUseMonet(true)
        store.setLoggingEnabled(false)

        assertEquals(AppTheme.DARK, store.state.value.themeMode)
        assertTrue(store.state.value.useMonet)
        assertFalse(store.state.value.loggingEnabled)
    }
}

package io.github.rhythmcache.dioxamine.scrcpy.config

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import io.github.rhythmcache.dioxamine.scrcpy.AddCustomDialogType

class ScrcpyPreferencesStoreTest {

    private class InMemorySharedPreferences : SharedPreferences {
        private val data = mutableMapOf<String, Any?>()

        override fun getAll(): MutableMap<String, *> = data.toMutableMap()
        override fun getString(key: String?, defValue: String?): String? = data[key] as? String ?: defValue
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            (data[key] as? Set<String>)?.toMutableSet() ?: defValues
        override fun getInt(key: String?, defValue: Int): Int = data[key] as? Int ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = data[key] as? Long ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = data[key] as? Float ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = data[key] as? Boolean ?: defValue
        override fun contains(key: String?): Boolean = data.containsKey(key)
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}

        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val pending = mutableMapOf<String, Any?>()
            private var clearAll = false

            override fun putString(key: String?, value: String?) = apply { if (key != null) pending[key] = value }
            override fun putStringSet(key: String?, values: MutableSet<String>?) = apply {
                if (key != null) pending[key] = values?.toSet()
            }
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
                data.putAll(pending)
            }
        }
    }

    @Test
    fun loadCustomOptions_defaultsAndSortedParsing() {
        val prefs = InMemorySharedPreferences()
        val store = ScrcpyPreferencesStore(prefs)

        val defaults = store.loadCustomOptions()
        assertFalse(defaults.allowCustomValues)
        assertTrue(defaults.customMaxSizes.isEmpty())

        prefs.edit()
            .putBoolean(ScrcpyPreferencesStore.KEY_ALLOW_CUSTOM_VALUES, true)
            .putStringSet(ScrcpyPreferencesStore.KEY_CUSTOM_FPS, mutableSetOf("120", "bad", "90"))
            .apply()

        val loaded = store.loadCustomOptions()
        assertTrue(loaded.allowCustomValues)
        assertEquals(listOf(90, 120), loaded.customFps)
    }

    @Test
    fun saveCustomValues_writesExpectedKey() {
        val prefs = InMemorySharedPreferences()
        val store = ScrcpyPreferencesStore(prefs)

        store.saveCustomValues(AddCustomDialogType.DPI, listOf(280, 560))
        assertEquals(setOf("280", "560"), prefs.getStringSet(ScrcpyPreferencesStore.KEY_CUSTOM_DPIS, mutableSetOf()))
    }
}

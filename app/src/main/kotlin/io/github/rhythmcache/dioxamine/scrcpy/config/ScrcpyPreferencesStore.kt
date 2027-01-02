package io.github.rhythmcache.dioxamine.scrcpy.config

import android.content.Context
import android.content.SharedPreferences
import io.github.rhythmcache.dioxamine.scrcpy.AddCustomDialogType

internal data class ScrcpyCustomOptions(
    val allowCustomValues: Boolean = false,
    val customMaxSizes: List<Int> = emptyList(),
    val customFps: List<Int> = emptyList(),
    val customBitrates: List<Int> = emptyList(),
    val customAudioBitrates: List<Int> = emptyList(),
    val customDpis: List<Int> = emptyList()
)

internal class ScrcpyPreferencesStore(
    private val prefs: SharedPreferences
) {
    constructor(context: Context) : this(
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    )

    fun loadCustomOptions(): ScrcpyCustomOptions = ScrcpyCustomOptions(
        allowCustomValues = prefs.getBoolean(KEY_ALLOW_CUSTOM_VALUES, false),
        customMaxSizes = readIntList(KEY_CUSTOM_MAX_SIZES),
        customFps = readIntList(KEY_CUSTOM_FPS),
        customBitrates = readIntList(KEY_CUSTOM_BITRATES),
        customAudioBitrates = readIntList(KEY_CUSTOM_AUDIO_BITRATES),
        customDpis = readIntList(KEY_CUSTOM_DPIS)
    )

    fun saveCustomValues(type: AddCustomDialogType, values: List<Int>) {
        val key = when (type) {
            AddCustomDialogType.MAX_SIZE -> KEY_CUSTOM_MAX_SIZES
            AddCustomDialogType.FPS -> KEY_CUSTOM_FPS
            AddCustomDialogType.BITRATE -> KEY_CUSTOM_BITRATES
            AddCustomDialogType.AUDIO_BITRATE -> KEY_CUSTOM_AUDIO_BITRATES
            AddCustomDialogType.DPI -> KEY_CUSTOM_DPIS
        }
        prefs.edit().putStringSet(key, values.map { it.toString() }.toSet()).apply()
    }

    private fun readIntList(key: String): List<Int> =
        prefs.getStringSet(key, emptySet())
            ?.mapNotNull { it.toIntOrNull() }
            ?.sorted()
            ?: emptyList()

    companion object {
        const val PREFS_NAME = "settings"
        const val KEY_ALLOW_CUSTOM_VALUES = "scrcpy_allow_custom_values"
        const val KEY_CUSTOM_MAX_SIZES = "scrcpy_custom_max_sizes"
        const val KEY_CUSTOM_FPS = "scrcpy_custom_fps"
        const val KEY_CUSTOM_BITRATES = "scrcpy_custom_bitrates"
        const val KEY_CUSTOM_AUDIO_BITRATES = "scrcpy_custom_audio_bitrates"
        const val KEY_CUSTOM_DPIS = "scrcpy_custom_dpis"
    }
}

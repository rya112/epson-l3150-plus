package io.github.rya112.l3150plus

import android.content.SharedPreferences
import io.github.rya112.l3150plus.core.Media
import io.github.rya112.l3150plus.core.Paper
import io.github.rya112.l3150plus.core.PrintSettings
import io.github.rya112.l3150plus.core.Quality
import kotlin.test.Test
import kotlin.test.assertEquals

class PreferencesTest {
    private val values = mutableMapOf<String, Any?>()

    /** Another instance over the same values stands for the app being opened again. */
    private fun reopened() = Preferences(MemoryStore(values))

    @Test
    fun startsWithTheDefaults() {
        assertEquals(PrintSettings(), reopened().settings)
        assertEquals(false, reopened().fillPhotos)
    }

    @Test
    fun remembersTheLastOptionsExceptThePaperType() {
        val chosen = PrintSettings(Paper.PHOTO_10X15, Media.PHOTO_GLOSSY, Quality.HIGH, grayscale = true, slow = true, brightness = -20, contrast = 50)
        reopened().settings = chosen
        reopened().fillPhotos = true
        assertEquals(chosen.copy(media = Media.PLAIN), reopened().settings)
        assertEquals(true, reopened().fillPhotos)
    }

    @Test
    fun ignoresNamesFromAnotherVersion() {
        values["paper"] = "A3"
        values["quality"] = ""
        assertEquals(PrintSettings(), reopened().settings)
    }

    @Test
    fun keepsBrightnessAndContrastInRange() {
        values["brightness"] = 200
        values["contrast"] = -200
        assertEquals(PrintSettings(brightness = 50, contrast = -50), reopened().settings)
    }

    @Test
    fun developerModeIsOffUntilChosen() {
        assertEquals(false, reopened().developer)
        reopened().developer = true
        assertEquals(true, reopened().developer)
    }

    private class MemoryStore(private val values: MutableMap<String, Any?>) : SharedPreferences, SharedPreferences.Editor {
        @Suppress("UNCHECKED_CAST")
        private fun <T> get(key: String?, default: T): T = if (key in values) values[key] as T else default
        private fun put(key: String?, value: Any?) = apply { values[key!!] = value }

        override fun getAll(): MutableMap<String, *> = values
        override fun getString(key: String?, defValue: String?): String? = get(key, defValue)
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? = get(key, defValues)
        override fun getInt(key: String?, defValue: Int): Int = get(key, defValue)
        override fun getLong(key: String?, defValue: Long): Long = get(key, defValue)
        override fun getFloat(key: String?, defValue: Float): Float = get(key, defValue)
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = get(key, defValue)
        override fun contains(key: String?): Boolean = key in values
        override fun edit(): SharedPreferences.Editor = this
        override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit

        override fun putString(key: String?, value: String?): SharedPreferences.Editor = put(key, value)
        override fun putStringSet(key: String?, values: MutableSet<String>?): SharedPreferences.Editor = put(key, values)
        override fun putInt(key: String?, value: Int): SharedPreferences.Editor = put(key, value)
        override fun putLong(key: String?, value: Long): SharedPreferences.Editor = put(key, value)
        override fun putFloat(key: String?, value: Float): SharedPreferences.Editor = put(key, value)
        override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor = put(key, value)
        override fun remove(key: String?): SharedPreferences.Editor = apply { values.remove(key) }
        override fun clear(): SharedPreferences.Editor = apply { values.clear() }
        override fun commit(): Boolean = true
        override fun apply() = Unit
    }
}

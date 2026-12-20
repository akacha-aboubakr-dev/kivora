package com.kivora.tv.util

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged

/** Lightweight synchronous settings store with reactive reads. */
class Prefs(ctx: Context) {
    val sp: SharedPreferences = ctx.getSharedPreferences("kivora", Context.MODE_PRIVATE)

    private fun <T> flowOf(key: String, read: () -> T): Flow<T> = callbackFlow {
        val l = SharedPreferences.OnSharedPreferenceChangeListener { _, k -> if (k == key) trySend(read()) }
        sp.registerOnSharedPreferenceChangeListener(l)
        trySend(read())
        awaitClose { sp.unregisterOnSharedPreferenceChangeListener(l) }
    }.distinctUntilChanged().conflate()

    inner class Bool(private val key: String, private val def: Boolean) {
        var value: Boolean get() = sp.getBoolean(key, def); set(v) = sp.edit().putBoolean(key, v).apply()
        val flow: Flow<Boolean> get() = flowOf(key) { value }
    }
    inner class IntP(private val key: String, private val def: Int) {
        var value: Int get() = sp.getInt(key, def); set(v) = sp.edit().putInt(key, v).apply()
        val flow: Flow<Int> get() = flowOf(key) { value }
    }
    inner class LongP(private val key: String, private val def: Long) {
        var value: Long get() = sp.getLong(key, def); set(v) = sp.edit().putLong(key, v).apply()
        val flow: Flow<Long> get() = flowOf(key) { value }
    }
    inner class Str(private val key: String, private val def: String) {
        var value: String get() = sp.getString(key, def) ?: def; set(v) = sp.edit().putString(key, v).apply()
        val flow: Flow<String> get() = flowOf(key) { value }
    }

    val activeProfile = LongP("activeProfile", 0)
    val dedupe = Bool("dedupe", true)
    val liveFormat = Str("liveFormat", "ts")           // m3u8 | ts
    val player = Str("player", "internal")            // internal | package name
    val bufferSec = IntP("bufferSec", 20)
    val aspect = IntP("aspect", 0)                    // 0 fit, 1 fill, 2 zoom, 3 16:9, 4 4:3
    val epgOffsetMin = IntP("epgOffsetMin", 0)
    val catchupOffsetH = IntP("catchupOffsetH", 0)
    val autoUpdateHours = IntP("autoUpdateHours", 12)
    val startOnLast = Bool("startOnLast", false)
    val bootStart = Bool("bootStart", false)
    val hideAdult = Bool("hideAdult", true)
    val userAgent = Str("userAgent", "")
    val tmdb = Bool("tmdb", true)
    val timeshift = Bool("timeshift", true)
    val timeshiftMin = IntP("timeshiftMin", 30)
    val recordDir = Str("recordDir", "")
    val lastChannel = LongP("lastChannel", 0)
    val lastCategory = LongP("lastCategory", 0)
    val tmdbKey = Str("tmdbKey", "")                    // user-supplied TMDB v3 key or read token (never shipped in the APK)
    val lastChannelKey = Str("lastChannelKey", "")      // stable across library refreshes (ids are not)
    val favFolders = Str("favFolders", "")            // newline-separated folder keys (kind|name), survives playlist refresh
    val folderSort = Str("folderSort", "provider")    // provider | az | custom
    val folderOrder = Str("folderOrder", "")          // custom order, newline-separated folder keys
    val pin = Str("pin", "")
    val epgDays = IntP("epgDays", 3)
    val showBadges = Bool("showBadges", true)
    val hwDecoder = Bool("hwDecoder", true)
    val autoplayNext = Bool("autoplayNext", true)
    val skipIntroSec = IntP("skipIntroSec", 0)
    val clock24 = Bool("clock24", true)
    val epgAutoMatch = Bool("epgAutoMatch", true)
}

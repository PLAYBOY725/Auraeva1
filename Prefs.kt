package com.friday.ai

import android.content.Context
import org.json.JSONArray

/** All settings + memory, stored privately on the phone. */
object Prefs {
    const val DEFAULT_CLAUDE_MODEL = "claude-sonnet-5-5"
    const val DEFAULT_GEMINI_MODEL = "gemini-3.8-flash"

    private fun sp(c: Context) = c.getSharedPreferences("friday", Context.MODE_PRIVATE)
    fun get(c: Context, k: String, d: String): String = sp(c).getString(k, d) ?: d
    fun put(c: Context, k: String, v: String) { sp(c).edit().putString(k, v).apply() }
    fun getBool(c: Context, k: String, d: Boolean): Boolean = sp(c).getBoolean(k, d)
    fun putBool(c: Context, k: String, v: Boolean) { sp(c).edit().putBoolean(k, v).apply() }

    /** "claude" or "gemini" */
    fun provider(c: Context) = get(c, "provider", "claude")
    fun claudeKey(c: Context) = get(c, "claude_key", "").trim()
    fun geminiKey(c: Context) = get(c, "gemini_key", "").trim()
    fun claudeModel(c: Context) = get(c, "claude_model", DEFAULT_CLAUDE_MODEL).trim().ifEmpty { DEFAULT_CLAUDE_MODEL }
    fun geminiModel(c: Context) = get(c, "gemini_model", DEFAULT_GEMINI_MODEL).trim().ifEmpty { DEFAULT_GEMINI_MODEL }
    fun activeKey(c: Context) = if (provider(c) == "gemini") geminiKey(c) else claudeKey(c)

    fun userName(c: Context) = get(c, "user_name", "Boss").trim().ifEmpty { "Boss" }
    fun sttLang(c: Context) = get(c, "stt_lang", "hi-IN")
    fun ttsLang(c: Context) = get(c, "tts_lang", "en-IN")
    fun ttsRate(c: Context) = get(c, "tts_rate", "1.0").toFloatOrNull() ?: 1f
    fun ttsOn(c: Context) = getBool(c, "tts_on", true)
    fun convMode(c: Context) = getBool(c, "conv_mode", true)
    fun bargeIn(c: Context) = getBool(c, "barge_in", true)

    fun memories(c: Context): List<String> = readList(c, "memories")
    fun setMemories(c: Context, l: List<String>) = put(c, "memories", JSONArray(l).toString())

    /** Saved chat (role|text) so History survives restarts. */
    fun chat(c: Context): List<String> = readList(c, "chat")
    fun setChat(c: Context, l: List<String>) = put(c, "chat", JSONArray(l.takeLast(120)).toString())

    private fun readList(c: Context, k: String): List<String> = try {
        val a = JSONArray(get(c, k, "[]"))
        List(a.length()) { a.optString(it) }
    } catch (e: Exception) {
        emptyList()
    }
}

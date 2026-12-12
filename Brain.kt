package com.friday.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

data class ToolCall(val id: String, val name: String, val args: JSONObject)
data class BrainReply(val text: String, val calls: List<ToolCall>, val stopReason: String)
data class CallResult(val call: ToolCall, val text: String, val imageB64: String?)

/**
 * Provider abstraction: the agent loop talks to this, so Claude / Gemini can be swapped
 * without touching anything else.
 */
interface Brain {
    fun start(userText: String)
    suspend fun next(system: String): BrainReply
    fun addResults(results: List<CallResult>)

    companion object {
        fun create(provider: String, key: String, model: String): Brain =
            if (provider == "gemini") GeminiBrain(key, model) else ClaudeBrain(key, model)
    }
}

class RetryableException(msg: String) : IOException(msg)

internal suspend fun postJson(url: String, headers: Map<String, String>, body: String): JSONObject {
    var last: Exception? = null
    repeat(3) { attempt ->
        try {
            return withContext(Dispatchers.IO) {
                val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    doOutput = true
                    connectTimeout = 20_000
                    readTimeout = 120_000
                    setRequestProperty("Content-Type", "application/json")
                    headers.forEach { (k, v) -> setRequestProperty(k, v) }
                }
                try {
                    conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                    val code = conn.responseCode
                    val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                    val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
                    when {
                        code in 200..299 -> JSONObject(text)
                        code == 429 || code == 529 || code >= 500 -> throw RetryableException("API busy ($code): ${text.take(300)}")
                        else -> throw IOException("API error $code: ${text.take(400)}")
                    }
                } finally {
                    conn.disconnect()
                }
            }
        } catch (e: RetryableException) {
            last = e
            delay(2000L * (attempt + 1))
        }
    }
    throw last ?: IOException("API request failed")
}

// ---------------------------------------------------------------- Claude (Anthropic)

class ClaudeBrain(private val key: String, private val model: String) : Brain {
    private val messages = JSONArray()
    private var webSearch = true

    override fun start(userText: String) {
        messages.put(JSONObject().put("role", "user").put("content", userText))
    }

    override suspend fun next(system: String): BrainReply {
        compact()
        val tools = JSONArray()
        for (idx in 0 until Tools.declarations.length()) {
            val t = Tools.declarations.getJSONObject(idx)
            tools.put(
                JSONObject()
                    .put("name", t.getString("name"))
                    .put("description", t.getString("description"))
                    .put("input_schema", t.optJSONObject("parameters") ?: JSONObject().put("type", "object").put("properties", JSONObject()))
            )
        }
        if (webSearch) {
            tools.put(JSONObject().put("type", "web_search_20250305").put("name", "web_search").put("max_uses", 3))
        }
        val body = JSONObject()
            .put("model", model)
            .put("max_tokens", 2048)
            .put("system", system)
            .put("tools", tools)
            .put("messages", messages)
        val resp = try {
            postJson(
                "https://api.anthropic.com/v1/messages",
                mapOf("x-api-key" to key, "anthropic-version" to "2023-06-01"),
                body.toString()
            )
        } catch (e: IOException) {
            if (webSearch && (e.message ?: "").contains("web_search", ignoreCase = true)) {
                webSearch = false
                return next(system)
            }
            throw e
        }
        val content = resp.optJSONArray("content") ?: JSONArray()
        messages.put(JSONObject().put("role", "assistant").put("content", content))
        val text = StringBuilder()
        val calls = ArrayList<ToolCall>()
        for (i in 0 until content.length()) {
            val b = content.optJSONObject(i) ?: continue
            when (b.optString("type")) {
                "text" -> text.append(b.optString("text"))
                "tool_use" -> calls.add(ToolCall(b.optString("id"), b.optString("name"), b.optJSONObject("input") ?: JSONObject()))
            }
        }
        return BrainReply(text.toString().trim(), calls, resp.optString("stop_reason"))
    }

    override fun addResults(results: List<CallResult>) {
        val blocks = JSONArray()
        for (r in results) {
            val c = JSONArray().put(JSONObject().put("type", "text").put("text", r.text.ifEmpty { "ok" }))
            if (r.imageB64 != null) {
                c.put(
                    JSONObject().put("type", "image").put(
                        "source",
                        JSONObject().put("type", "base64").put("media_type", "image/jpeg").put("data", r.imageB64)
                    )
                )
            }
            blocks.put(JSONObject().put("type", "tool_result").put("tool_use_id", r.call.id).put("content", c))
        }
        messages.put(JSONObject().put("role", "user").put("content", blocks))
    }

    /** Old screen dumps and screenshots are dropped to keep requests small and cheap. */
    private fun compact() {
        val last = messages.length() - 1
        for (i in 0 until last) {
            val m = messages.optJSONObject(i) ?: continue
            if (m.optString("role") != "user") continue
            val blocks = m.optJSONArray("content") ?: continue
            for (j in 0 until blocks.length()) {
                val b = blocks.optJSONObject(j) ?: continue
                if (b.optString("type") != "tool_result") continue
                val c = b.optJSONArray("content") ?: continue
                for (k in c.length() - 1 downTo 0) {
                    val part = c.optJSONObject(k) ?: continue
                    if (part.optString("type") == "image") c.remove(k)
                    else if (part.optString("type") == "text" && part.optString("text").length > 600) {
                        part.put("text", part.optString("text").take(200) + " …(purana screen, hata diya)")
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- Gemini (Google)

class GeminiBrain(private val key: String, private val model: String) : Brain {
    private val contents = JSONArray()

    override fun start(userText: String) {
        contents.put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", userText))))
    }

    override suspend fun next(system: String): BrainReply {
        compact()
        val body = JSONObject()
            .put("system_instruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
            .put("contents", contents)
            .put("tools", JSONArray().put(JSONObject().put("functionDeclarations", Tools.declarations)))
        val resp = postJson(
            "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent",
            mapOf("x-goog-api-key" to key),
            body.toString()
        )
        val cand = resp.optJSONArray("candidates")?.optJSONObject(0)
            ?: throw IOException("Gemini ne jawab nahi diya: ${resp.optJSONObject("promptFeedback") ?: ""}")
        val content = cand.optJSONObject("content") ?: JSONObject().put("parts", JSONArray())
        if (!content.has("role")) content.put("role", "model")
        val parts = content.optJSONArray("parts") ?: JSONArray()
        // Keep the model turn verbatim (includes thought signatures Gemini needs back)
        if (parts.length() > 0) contents.put(content)
        val text = StringBuilder()
        val calls = ArrayList<ToolCall>()
        for (i in 0 until parts.length()) {
            val p = parts.optJSONObject(i) ?: continue
            p.optJSONObject("functionCall")?.let {
                calls.add(ToolCall(it.optString("id", ""), it.optString("name"), it.optJSONObject("args") ?: JSONObject()))
            }
            if (p.has("text") && !p.optBoolean("thought", false)) text.append(p.optString("text"))
        }
        return BrainReply(text.toString().trim(), calls, cand.optString("finishReason"))
    }

    override fun addResults(results: List<CallResult>) {
        val parts = JSONArray()
        var image: String? = null
        for (r in results) {
            val fr = JSONObject().put("name", r.call.name).put("response", JSONObject().put("result", r.text))
            if (r.call.id.isNotEmpty()) fr.put("id", r.call.id)
            parts.put(JSONObject().put("functionResponse", fr))
            if (r.imageB64 != null) image = r.imageB64
        }
        if (image != null) {
            parts.put(JSONObject().put("inlineData", JSONObject().put("mimeType", "image/jpeg").put("data", image)))
        }
        contents.put(JSONObject().put("role", "user").put("parts", parts))
    }

    private fun compact() {
        val last = contents.length() - 1
        for (i in 0 until last) {
            val c = contents.optJSONObject(i) ?: continue
            if (c.optString("role") != "user") continue
            val parts = c.optJSONArray("parts") ?: continue
            for (k in parts.length() - 1 downTo 0) {
                val p = parts.optJSONObject(k) ?: continue
                if (p.has("inlineData")) {
                    parts.remove(k)
                    continue
                }
                val res = p.optJSONObject("functionResponse")?.optJSONObject("response") ?: continue
                val t = res.optString("result")
                if (t.length > 600) res.put("result", t.take(200) + " …(purana screen, hata diya)")
            }
        }
    }
}

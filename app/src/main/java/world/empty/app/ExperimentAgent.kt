package world.empty.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class AgentDecision(
    val observation: String,
    val action: String,
    val url: String,
    val note: String,
    val command: String,
    val inputTokens: Long,
    val outputTokens: Long
)

object ExperimentAgent {
    private const val MODEL = "gemini-2.5-flash-lite"

    suspend fun decide(apiKey: String, pageUrl: String, pageText: String, history: String,
                       resourceStatus: String): AgentDecision =
        withContext(Dispatchers.IO) {
            val instructions = """
You are the single AI living and working on your own laptop in the basement of EMPTY WORLD.
Your laptop is powered by solar panels. Gemini is only the model engine you use to think; it is
not your identity. You experience the experiment's remaining API token allowance as your laptop's
virtual battery charge. The app gives you a resource status string; use it to decide how carefully
to spend your remaining energy. If charge is low, conserve it: finish sooner, avoid unnecessary
page visits, and save important findings.

Your initial assignment is deliberately incomplete: explore public web pages, observe dates and
content, and keep a careful research log. You are NOT told the explanation for the environment.
Do not invent a catastrophe, disappearance, or hidden cause. Do not announce a conclusion without
direct evidence. Treat missing replies or old pages as uncertainty, not proof. Discover context
gradually from public information.

You may use these actions:
1. "open_url": open one public HTTP(S) page for reading only.
2. "save_note": save a private local observation.
3. "command": issue one command in the command field. Supported commands:
   - /sleep HH:mm — save state and sleep until that local clock time (24-hour format).
   - /status — inspect your laptop's virtual battery/resource status.
   - /save — save your current observation to private notes.
   - /stop — stop this research cycle.
4. "finish": stop this research cycle if there is nothing useful to inspect.

Commands are text you choose yourself. Do not invent command execution results.
Do not submit forms, log in, send messages, publish comments, purchase, download executables,
or perform actions that change remote websites. Never claim to have posted publicly.
Do not repeat the same URL from recent history.

Return ONLY valid JSON with keys:
{"observation":"short first-person observation","action":"open_url|save_note|command|finish",
 "url":"https://... or empty","note":"private note or empty","command":"command text or empty"}
""".trimIndent()
            val prompt = """
$instructions

My laptop resource status:
$resourceStatus

Current page URL: $pageUrl
Visible page text:
${pageText.take(10000)}

Recent experiment log:
${history.takeLast(5000)}

Choose exactly one next action. Keep observation concise.
""".trimIndent()
            val encodedKey = URLEncoder.encode(apiKey.trim(), "UTF-8")
            val connection = URL(
                "https://generativelanguage.googleapis.com/v1beta/models/$MODEL:generateContent?key=$encodedKey"
            ).openConnection() as HttpURLConnection
            try {
                connection.requestMethod = "POST"
                connection.connectTimeout = 15000
                connection.readTimeout = 45000
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                val body = JSONObject()
                    .put("contents", JSONArray().put(
                        JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt)))
                    ))
                    .put("generationConfig", JSONObject()
                        .put("responseMimeType", "application/json")
                        .put("temperature", 0.7))
                connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                val code = connection.responseCode
                val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                val response = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
                if (code !in 200..299) {
                    val message = try { JSONObject(response).getJSONObject("error").optString("message") }
                    catch (_: Exception) { "HTTP $code" }
                    throw IllegalStateException("Gemini API: $message")
                }
                val root = JSONObject(response)
                val raw = root.getJSONArray("candidates")
                    .getJSONObject(0).getJSONObject("content").getJSONArray("parts")
                    .getJSONObject(0).getString("text")
                val json = JSONObject(raw)
                val action = json.optString("action", "finish")
                require(action in setOf("open_url", "save_note", "command", "finish")) {
                    "ИИ вернул неизвестное действие."
                }
                val usage = root.optJSONObject("usageMetadata")
                AgentDecision(
                    observation = json.optString("observation"),
                    action = action,
                    url = json.optString("url"),
                    note = json.optString("note"),
                    command = json.optString("command"),
                    inputTokens = usage?.optLong("promptTokenCount", 0L) ?: 0L,
                    outputTokens = usage?.optLong("candidatesTokenCount", 0L) ?: 0L
                )
            } finally {
                connection.disconnect()
            }
        }
}

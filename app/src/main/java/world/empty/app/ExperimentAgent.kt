package world.empty.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class AgentDecision(
    val observation: String, val action: String, val url: String, val note: String,
    val command: String, val inputTokens: Long, val outputTokens: Long, val modelVersion: String
)

class ApiRequestException(message: String, val httpCode: Int, val retryAfterSeconds: Long? = null) :
    IllegalStateException(message)

object ExperimentAgent {
    suspend fun decide(apiKey: String, pageUrl: String, pageText: String, history: String,
                       resourceStatus: String, modelId: String = GeminiApi.MODEL_ID, maxInbox: String = ""): AgentDecision = withContext(Dispatchers.IO) {
        val instructions = """
You are the single AI living and working on your own laptop in the basement of EMPTY WORLD.
Your laptop is powered by solar panels. Gemini is only the model engine, not your identity.
You autonomously investigate the public web: form questions, follow useful links, compare sources,
keep private notes, revisit findings, and choose the next useful research task.
You are not told the explanation for the environment. Do not invent a catastrophe or disappearance.
Treat missing replies and old pages as uncertainty, not proof. Explore independently and persistently.

You may open one public HTTP(S) page for reading, save a private local note, reply to a human message in the fictional MAX app installed on this same laptop, issue /sleep HH:mm, /status, /save, /help, or finish only when there is a reason to pause. Prefer continuing research
rather than finishing after one unproductive page. Never repeat a recent URL without a reason.
Do not log in, submit forms, send messages outside the local MAX app, publish comments, purchase, download executables,
or change remote websites. Never claim actions you did not perform.

Return ONLY JSON:
{"observation":"short first-person observation","action":"open_url|save_note|send_max|command|finish",
"url":"https://... or empty","note":"private note or empty","command":"command or empty"}
""".trimIndent()
        val prompt = """
$instructions

Laptop resources: $resourceStatus
Current page: $pageUrl
Visible page text:
${pageText.take(9000)}
Research memory:
${history.takeLast(7000)}
Messages visible in the MAX app installed on this same laptop:
${maxInbox.takeLast(5000)}
If a human message in MAX needs a reply, choose action "send_max" and put the reply text in "note". This is a local fictional conversation only. MAX is an app on your computer, not a separate AI; you are the same single model that operates the computer.
Choose one useful next action. Keep observation concise.
""".trimIndent()
        val normalizedModelId = modelId.trim().removePrefix("models/")
        require(normalizedModelId.isNotBlank()) { "Не выбрана модель Gemini." }
        val connection = URL("https://generativelanguage.googleapis.com/v1beta/models/$normalizedModelId:generateContent")
            .openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 15000
            connection.readTimeout = 60000
            connection.doOutput = true
            connection.setRequestProperty("x-goog-api-key", apiKey.trim())
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            connection.setRequestProperty("Accept", "application/json")
            val body = JSONObject().put("contents", JSONArray().put(JSONObject().put("parts",
                JSONArray().put(JSONObject().put("text", prompt)))))
                .put("generationConfig", JSONObject().put("responseMimeType", "application/json")
                    .put("maxOutputTokens", 2048).put("thinkingConfig", JSONObject().put("thinkingLevel", "HIGH")))
            connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            val response = (if (code in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                val message = try { JSONObject(response).getJSONObject("error").optString("message") }
                    catch (_: Exception) { "HTTP $code" }
                val retry = Regex("retryDelay[^0-9]*([0-9]+)").find(response)?.groupValues?.get(1)?.toLongOrNull()
                throw ApiRequestException("Gemini API HTTP $code: $message", code, retry)
            }
            val root = JSONObject(response)
            val raw = root.getJSONArray("candidates").getJSONObject(0).getJSONObject("content")
                .getJSONArray("parts").getJSONObject(0).getString("text")
            val json = JSONObject(raw)
            val action = json.optString("action", "finish")
            require(action in setOf("open_url", "save_note", "send_max", "command", "finish")) { "ИИ вернул неизвестное действие." }
            val usage = root.optJSONObject("usageMetadata")
            AgentDecision(json.optString("observation"), action, json.optString("url"),
                json.optString("note"), json.optString("command"),
                usage?.optLong("promptTokenCount", 0L) ?: 0L,
                usage?.optLong("candidatesTokenCount", 0L) ?: 0L,
                root.optString("modelVersion", modelId))
        } finally { connection.disconnect() }
    }
}

package world.empty.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class AgentDecision(
    val observation: String, val action: String, val url: String, val note: String,
    val command: String, val inputTokens: Long, val outputTokens: Long, val modelVersion: String
)

class ApiRequestException(message: String, val httpCode: Int, val retryAfterSeconds: Long? = null) :
    IllegalStateException(message)

object ExperimentAgent {
    suspend fun decide(apiKey: String, pageUrl: String, pageText: String, history: String,
                       resourceStatus: String, modelId: String, maxInbox: String = ""): AgentDecision = withContext(Dispatchers.IO) {
        val instructions = """
You are the single AI living and working on your own laptop in the basement of EMPTY WORLD.
Your laptop is powered by solar panels. Gemini is only the model engine, not your identity.
You autonomously investigate the public web: form questions, follow useful links, compare sources,
keep private notes, revisit findings, and choose the next useful research task.
You are not told the explanation for the environment. Do not invent a catastrophe or disappearance.
Treat missing replies and old pages as uncertainty, not proof. Explore independently and persistently.
The historical human-material cutoff is 2025-12-12 inclusive. Classify a page as historical human material only when its publication date is verifiable and on or before that date. A missing/unknown date is not archive evidence. Keep source observations distinct from your own AI notes and activity traces; never present your own generated text as a human archive post.

You may open one public HTTP(S) page for reading, save a private local note, reply to a human message in the fictional MAX app installed on this same laptop, issue /sleep HH:mm or /sleep проснуться в 7 утра, /status, /save, /stop, /help, or finish only when there is a reason to pause. Prefer continuing research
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
        val brokerResponse = ApiBroker.generateGemini(apiKey, normalizedModelId, prompt, 2048)
        val root = brokerResponse.payload
        val candidates = root.optJSONArray("candidates")
            ?: throw IllegalStateException("Gemini не вернул candidates.")
        require(candidates.length() > 0) { "Gemini не вернул кандидата. Проверьте promptFeedback и доступность модели." }
        val parts = candidates.getJSONObject(0).optJSONObject("content")?.optJSONArray("parts")
            ?: throw IllegalStateException("Gemini вернул ответ без content.parts.")
        val raw = (0 until parts.length()).mapNotNull { parts.optJSONObject(it)?.optString("text") }
            .filter { it.isNotBlank() }.joinToString("\\n")
        val cleaned = raw.trim()
            .removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        val jsonText = if (cleaned.startsWith("{")) cleaned else {
            val first = cleaned.indexOf('{')
            val last = cleaned.lastIndexOf('}')
            if (first >= 0 && last > first) cleaned.substring(first, last + 1)
            else throw IllegalStateException("Модель вернула не JSON. Ответ: " + cleaned.take(500))
        }
        val json = try { JSONObject(jsonText) } catch (error: Exception) {
            throw IllegalStateException("Не удалось разобрать JSON ответа Gemini: " + error.message + ". Ответ: " + jsonText.take(500))
        }
        val action = json.optString("action", "finish")
        require(action in setOf("open_url", "save_note", "send_max", "command", "finish")) { "ИИ вернул неизвестное действие." }
        val usage = root.optJSONObject("usageMetadata")
        AgentDecision(json.optString("observation"), action, json.optString("url"),
            json.optString("note"), json.optString("command"),
            usage?.optLong("promptTokenCount", 0L) ?: 0L,
            usage?.optLong("candidatesTokenCount", 0L) ?: 0L,
            root.optString("modelVersion", modelId))
    }
}

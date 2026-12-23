package world.empty.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Provider boundary for model traffic. Credentials are transport-only and never part of prompts. */
interface ApiProvider {
    val id: String
    suspend fun request(apiKey: String, path: String, method: String, body: JSONObject? = null): JSONObject
}

data class BrokerResult(val payload: JSONObject, val httpStatus: Int)

object ApiBroker {
    private const val GEMINI_BASE = "https://generativelanguage.googleapis.com/v1beta"

    suspend fun getGemini(apiKey: String, path: String): JSONObject =
        requestGemini(apiKey, path, "GET", null)

    suspend fun postGemini(apiKey: String, path: String, body: JSONObject): JSONObject =
        requestGemini(apiKey, path, "POST", body)

    suspend fun generateGemini(apiKey: String, modelId: String, prompt: String, maxOutputTokens: Int = 2048): BrokerResult {
        val safeModel = modelId.trim().removePrefix("models/")
        require(safeModel.matches(Regex("[A-Za-z0-9._-]+"))) { "Некорректный идентификатор модели." }
        // Keep the request on the common GenerateContent schema. Optional thinkingConfig
        // and JSON MIME settings are not supported by every model returned by ListModels;
        // sending them unconditionally caused HTTP 400 for otherwise valid Gemini models.
        val jsonInstruction = "\nReturn exactly one valid JSON object. Do not wrap it in Markdown fences."
        val body = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("role", "user")
                .put("parts", JSONArray().put(JSONObject().put("text", prompt + jsonInstruction)))))
            .put("generationConfig", JSONObject().put("maxOutputTokens", maxOutputTokens))
        return BrokerResult(requestGemini(apiKey, "/models/" + safeModel + ":generateContent", "POST", body), 200)
    }

    private suspend fun requestGemini(apiKey: String, path: String, method: String, body: JSONObject?): JSONObject =
        withContext(Dispatchers.IO) {
            require(apiKey.isNotBlank()) { "API-ключ не настроен." }
            require(path.startsWith("/") && !path.contains("..")) { "Недопустимый путь API." }
            val connection = (URL(GEMINI_BASE + path).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = 15000
                readTimeout = 60000
                setRequestProperty("x-goog-api-key", apiKey.trim())
                setRequestProperty("Accept", "application/json")
                if (body != null) {
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                }
            }
            try {
                if (body != null) connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                val status = connection.responseCode
                val raw = (if (status in 200..299) connection.inputStream else connection.errorStream)
                    ?.bufferedReader()?.use { it.readText() }.orEmpty()
                if (status !in 200..299) {
                    val message = try { JSONObject(raw).getJSONObject("error").optString("message") }
                        catch (_: Exception) { raw.take(500).ifBlank { "HTTP " + status } }
                    val retry = Regex("retryDelay[^0-9]*([0-9]+)").find(raw)?.groupValues?.get(1)?.toLongOrNull()
                    throw ApiRequestException("Gemini API HTTP " + status + ": " + message, status, retry)
                }
                JSONObject(raw)
            } finally {
                connection.disconnect()
            }
        }
}

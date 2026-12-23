package world.empty.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Provider boundary for agent model traffic. API keys are transport credentials only. */
interface ApiProvider {
    val id: String
    suspend fun generate(apiKey: String, modelId: String, prompt: String, maxOutputTokens: Int): BrokerResult
}

data class BrokerResult(val payload: JSONObject, val httpStatus: Int)

object ApiBroker {
    private const val GEMINI_BASE = "https://generativelanguage.googleapis.com/v1beta"

    suspend fun generateGemini(apiKey: String, modelId: String, prompt: String, maxOutputTokens: Int = 2048): BrokerResult =
        withContext(Dispatchers.IO) {
            require(apiKey.isNotBlank()) { "API-ключ не настроен." }
            val safeModel = modelId.trim().removePrefix("models/")
            require(safeModel.matches(Regex("[A-Za-z0-9._-]+"))) { "Некорректный идентификатор модели." }
            val connection = (URL(GEMINI_BASE + "/models/" + safeModel + ":generateContent").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15000
                readTimeout = 60000
                doOutput = true
                setRequestProperty("x-goog-api-key", apiKey.trim())
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Accept", "application/json")
            }
            try {
                val body = JSONObject()
                    .put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt)))))
                    .put("generationConfig", JSONObject().put("responseMimeType", "application/json")
                        .put("maxOutputTokens", maxOutputTokens).put("thinkingConfig", JSONObject().put("thinkingLevel", "HIGH")))
                connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                val status = connection.responseCode
                val raw = (if (status in 200..299) connection.inputStream else connection.errorStream)
                    ?.bufferedReader()?.use { it.readText() }.orEmpty()
                if (status !in 200..299) {
                    val message = try { JSONObject(raw).getJSONObject("error").optString("message") }
                        catch (_: Exception) { raw.take(500).ifBlank { "HTTP " + status } }
                    val retry = Regex("retryDelay[^0-9]*([0-9]+)").find(raw)?.groupValues?.get(1)?.toLongOrNull()
                    throw ApiRequestException("Gemini API HTTP " + status + ": " + message, status, retry)
                }
                BrokerResult(JSONObject(raw), status)
            } finally {
                connection.disconnect()
            }
        }
}

package world.empty.app

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class ApiKeyStore(context: Context, namespace: String = "default") {
    private val safeNamespace = namespace.replace(Regex("[^A-Za-z0-9_-]"), "_").take(48)
    private val prefs = context.getSharedPreferences("empty_world_secure_api_$safeNamespace", Context.MODE_PRIVATE)
    private val alias = "empty_world_api_$safeNamespace"
    fun hasKey() = prefs.contains("ciphertext") && prefs.contains("iv")
    fun save(apiKey: String) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
        val encrypted = cipher.doFinal(apiKey.toByteArray(Charsets.UTF_8))
        prefs.edit().putString("ciphertext", Base64.encodeToString(encrypted, Base64.NO_WRAP))
            .putString("iv", Base64.encodeToString(cipher.iv, Base64.NO_WRAP)).apply()
    }
    fun read(): String? = if (!hasKey()) null else try {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        val iv = Base64.decode(prefs.getString("iv", null), Base64.NO_WRAP)
        val encrypted = Base64.decode(prefs.getString("ciphertext", null), Base64.NO_WRAP)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), GCMParameterSpec(128, iv))
        String(cipher.doFinal(encrypted), Charsets.UTF_8)
    } catch (_: Exception) { null }
    fun clear() {
        prefs.edit().clear().apply()
        try {
            val keyStore = java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            if (keyStore.containsAlias(alias)) keyStore.deleteEntry(alias)
        } catch (_: Exception) { }
    }
    private fun getOrCreateSecretKey(): SecretKey {
        val ks = java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(alias, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true).build())
        return generator.generateKey()
    }
}

data class GeminiChatResult(val text: String, val inputTokens: Long, val outputTokens: Long)

data class GeminiModelInfo(
    val id: String,
    val displayName: String,
    val inputTokenLimit: Long,
    val outputTokenLimit: Long,
    val version: String
)

object GeminiApi {
    const val MODEL_ID = ""
    private const val BASE = "https://generativelanguage.googleapis.com/v1beta"

    suspend fun listModels(apiKey: String): List<GeminiModelInfo> = withContext(Dispatchers.IO) {
        require(apiKey.isNotBlank()) { "Введите API-ключ Google AI Studio." }
        val result = mutableListOf<GeminiModelInfo>()
        var pageToken: String? = null
        var pages = 0
        do {
            val query = pageToken?.let { "?pageToken=" + java.net.URLEncoder.encode(it, "UTF-8") } ?: ""
            val root = ApiBroker.getGemini(apiKey, "/models$query")
            val models = root.optJSONArray("models") ?: JSONArray()
            for (i in 0 until models.length()) {
                val model = models.optJSONObject(i) ?: continue
                val methods = model.optJSONArray("supportedGenerationMethods") ?: JSONArray()
                if ((0 until methods.length()).none { methods.optString(it) == "generateContent" }) continue
                val id = model.optString("name").removePrefix("models/").trim()
                if (id.isBlank()) continue
                result += GeminiModelInfo(
                    id = id,
                    displayName = model.optString("displayName", id).ifBlank { id },
                    inputTokenLimit = model.optLong("inputTokenLimit", 0L),
                    outputTokenLimit = model.optLong("outputTokenLimit", 0L),
                    version = model.optString("version", "unknown")
                )
            }
            pageToken = root.optString("nextPageToken").takeIf { it.isNotBlank() }
            pages++
        } while (pageToken != null && pages < 20)
        result.distinctBy { it.id }.sortedWith(
            compareBy<GeminiModelInfo> { if (it.id.contains("flash", true)) 0 else 1 }
                .thenBy { it.displayName.lowercase() }
        )
    }

    suspend fun validate(apiKey: String, modelId: String = MODEL_ID): GeminiModelInfo = withContext(Dispatchers.IO) {
        require(apiKey.isNotBlank()) { "Введите API-ключ." }
        val normalizedId = modelId.trim().removePrefix("models/")
        require(normalizedId.isNotBlank()) { "Выберите модель из списка доступных моделей." }
        val model = listModels(apiKey).firstOrNull { it.id == normalizedId }
            ?: throw IllegalStateException("Ключ принят, но модель " + normalizedId + " не найдена среди моделей с поддержкой generateContent. Обновите список моделей.")
        val testBody = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts",
                JSONArray().put(JSONObject().put("text", "Reply with exactly OK.")))))
            .put("generationConfig", JSONObject().put("maxOutputTokens", 8))
        val root = ApiBroker.postGemini(apiKey, "/models/" + model.id + ":generateContent", testBody)
        val candidates = root.optJSONArray("candidates")
        if (candidates == null || candidates.length() == 0) {
            val feedback = root.optJSONObject("promptFeedback")?.optString("blockReason").orEmpty()
            throw IllegalStateException("API ответил HTTP 200, но модель не вернула кандидата" + if (feedback.isNotBlank()) ": " + feedback else ".")
        }
        model.copy(version = root.optString("modelVersion", model.version))
    }

    suspend fun chat(apiKey: String, modelId: String, history: List<String>): GeminiChatResult = withContext(Dispatchers.IO) {
        require(apiKey.isNotBlank()) { "Сначала сохраните API-ключ." }
        val normalizedId = modelId.trim().removePrefix("models/")
        require(normalizedId.isNotBlank()) { "Не выбрана модель Gemini." }
        // Gemini requires a user turn first and rejects adjacent turns with the same role.
        // Local system/error rows are UI diagnostics, not conversation turns for the model.
        val turns = mutableListOf<Pair<String, String>>()
        history.takeLast(40).forEach { line ->
            val split = line.indexOf(" · ")
            val sender = if (split >= 0) line.substring(0, split).trim() else "Человек"
            val message = if (split >= 0) line.substring(split + 3).trim() else line.trim()
            if (message.isBlank()) return@forEach
            val role = when (sender) {
                "Человек" -> "user"
                "ИИ", "Модель" -> "model"
                else -> null
            } ?: return@forEach
            if (turns.isNotEmpty() && turns.last().first == role) {
                turns[turns.lastIndex] = role to (turns.last().second + "\\n" + message)
            } else {
                turns += role to message
            }
        }
        while (turns.firstOrNull()?.first == "model") turns.removeAt(0)
        require(turns.isNotEmpty() && turns.last().first == "user") {
            "Для запроса Gemini нужно новое сообщение человека."
        }
        val contents = JSONArray()
        turns.forEach { (role, message) ->
            contents.put(JSONObject().put("role", role)
                .put("parts", JSONArray().put(JSONObject().put("text", message))))
        }
        val body = JSONObject().put("contents", contents)
            .put("generationConfig", JSONObject().put("maxOutputTokens", 1024))
        val response = ApiBroker.postGemini(apiKey, "/models/" + normalizedId + ":generateContent", body)
        val candidates = response.optJSONArray("candidates")
            ?: throw IllegalStateException("Gemini API вернул HTTP 200 без массива candidates.")
        if (candidates.length() == 0) throw IllegalStateException("Gemini API не вернул ответ-кандидат.")
        val parts = candidates.getJSONObject(0).getJSONObject("content").getJSONArray("parts")
        val text = (0 until parts.length()).mapNotNull { parts.optJSONObject(it)?.optString("text") }
            .filter { it.isNotBlank() }.joinToString("\n")
            .ifBlank { "Модель вернула пустой текстовый ответ." }
        val usage = response.optJSONObject("usageMetadata")
        GeminiChatResult(text, usage?.optLong("promptTokenCount", 0L) ?: 0L,
            usage?.optLong("candidatesTokenCount", 0L) ?: 0L)
    }

    private fun apiError(operation: String, code: Int, body: String): IllegalStateException {
        val message = try { JSONObject(body).getJSONObject("error").optString("message") } catch (_: Exception) { body.take(500) }
        val hint = when (code) {
            400 -> " Проверьте формат запроса и параметры модели."
            401 -> " Google отклонил API-ключ. Проверьте ключ в AI Studio."
            403 -> " У ключа или проекта нет разрешения на этот запрос."
            404 -> " Модель или endpoint недоступны этому проекту."
            429 -> " Превышен лимит запросов или токенов; проверьте квоты проекта."
            in 500..599 -> " Ошибка на стороне сервиса Google; повторите позже."
            else -> ""
        }
        return IllegalStateException(operation + ": HTTP " + code + ". " + message + hint)
    }
}

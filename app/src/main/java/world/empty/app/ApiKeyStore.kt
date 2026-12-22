package world.empty.app

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class ApiKeyStore(context: Context) {
    private val prefs = context.getSharedPreferences("empty_world_secure_api", Context.MODE_PRIVATE)
    private val alias = "empty_world_api_key_v1"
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
    fun clear() { prefs.edit().clear().apply() }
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

data class GeminiModelInfo(val id: String, val displayName: String, val inputTokenLimit: Long,
                           val outputTokenLimit: Long, val version: String)

object GeminiApi {
    const val MODEL_ID = "gemini-3.5-flash"
    suspend fun validate(apiKey: String, modelId: String = MODEL_ID): GeminiModelInfo = withContext(Dispatchers.IO) {
        require(apiKey.isNotBlank()) { "Введите API-ключ." }
        val key = URLEncoder.encode(apiKey.trim(), "UTF-8")
        val c = URL("https://generativelanguage.googleapis.com/v1beta/models?key=$key")
            .openConnection() as HttpURLConnection
        try {
            c.requestMethod = "GET"; c.connectTimeout = 15000; c.readTimeout = 20000
            val code = c.responseCode
            val body = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                val msg = try { JSONObject(body).getJSONObject("error").optString("message") } catch (_: Exception) { "HTTP $code" }
                throw IllegalStateException("Gemini API: $msg")
            }
            val models = JSONObject(body).optJSONArray("models") ?: JSONArray()
            var found: JSONObject? = null
            for (i in 0 until models.length()) {
                val m = models.optJSONObject(i) ?: continue
                val methods = m.optJSONArray("supportedGenerationMethods") ?: JSONArray()
                if (m.optString("name").removePrefix("models/") == modelId &&
                    (0 until methods.length()).any { methods.optString(it) == "generateContent" }) { found = m; break }
            }
            val m = found ?: throw IllegalStateException("API-ключ принят, но модель $modelId не доступна этому проекту.")
            val info = GeminiModelInfo(modelId, m.optString("displayName", "Gemini 3.5 Flash"),
                m.optLong("inputTokenLimit", 0L), m.optLong("outputTokenLimit", 0L), m.optString("version", "unknown"))
            val probe = URL("https://generativelanguage.googleapis.com/v1beta/models/$modelId:generateContent?key=$key")
                .openConnection() as HttpURLConnection
            try {
                probe.requestMethod = "POST"; probe.connectTimeout = 15000; probe.readTimeout = 20000
                probe.doOutput = true
                probe.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                val testBody = JSONObject().put("contents", JSONArray().put(JSONObject().put("parts",
                    JSONArray().put(JSONObject().put("text", "Reply with OK.")))))
                    .put("generationConfig", JSONObject().put("maxOutputTokens", 4))
                probe.outputStream.use { it.write(testBody.toString().toByteArray(Charsets.UTF_8)) }
                val probeCode = probe.responseCode
                val probeBody = (if (probeCode in 200..299) probe.inputStream else probe.errorStream)
                    ?.bufferedReader()?.use { it.readText() }.orEmpty()
                if (probeCode !in 200..299) {
                    val reason = try { JSONObject(probeBody).getJSONObject("error").optString("message") }
                        catch (_: Exception) { "HTTP $probeCode" }
                    throw IllegalStateException("Модель найдена, но тестовый generateContent не прошёл: $reason")
                }
                if (!JSONObject(probeBody).has("candidates"))
                    throw IllegalStateException("Тестовый запрос прошёл без ответа модели.")
            } finally { probe.disconnect() }
            info
        } finally { c.disconnect() }
    }
}

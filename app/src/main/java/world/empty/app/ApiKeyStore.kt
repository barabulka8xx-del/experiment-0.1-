package world.empty.app

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import android.security.keystore.KeyStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class ApiKeyStore(context: Context) {
    private val prefs = context.getSharedPreferences("empty_world_secure_api", Context.MODE_PRIVATE)
    private val alias = "empty_world_api_key_v1"

    fun hasKey(): Boolean = prefs.contains("ciphertext") && prefs.contains("iv")

    fun save(apiKey: String) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
        val encrypted = cipher.doFinal(apiKey.toByteArray(Charsets.UTF_8))
        prefs.edit()
            .putString("ciphertext", Base64.encodeToString(encrypted, Base64.NO_WRAP))
            .putString("iv", Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .apply()
    }

    fun read(): String? {
        if (!hasKey()) return null
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            val iv = Base64.decode(prefs.getString("iv", null), Base64.NO_WRAP)
            val encrypted = Base64.decode(prefs.getString("ciphertext", null), Base64.NO_WRAP)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(encrypted), Charsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    fun clear() {
        prefs.edit().clear().apply()
    }

    private fun getOrCreateSecretKey(): SecretKey {
        val keyStore = java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(alias, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }
}

object GeminiApi {
    private const val MODEL = "gemini-2.5-flash-lite"

    suspend fun validate(apiKey: String): String = withContext(Dispatchers.IO) {
        require(apiKey.isNotBlank()) { "Введите API-ключ." }
        val encodedKey = URLEncoder.encode(apiKey.trim(), "UTF-8")
        val connection = (URL(
            "https://generativelanguage.googleapis.com/v1beta/models/$MODEL:generateContent?key=$encodedKey"
        ).openConnection() as HttpURLConnection)
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 15000
            connection.readTimeout = 20000
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            val body = JSONObject()
                .put("contents", org.json.JSONArray().put(
                    JSONObject().put("parts", org.json.JSONArray().put(
                        JSONObject().put("text", "Reply with exactly: EMPTY WORLD API OK")
                    ))
                ))
                .toString()
            connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val response = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                val message = try {
                    JSONObject(response).getJSONObject("error").optString("message")
                } catch (_: Exception) { "HTTP $code" }
                throw IllegalStateException("Gemini API: $message")
            }
            val parsed = JSONObject(response)
            if (!parsed.has("candidates")) {
                throw IllegalStateException("API ответил, но не вернул результат модели.")
            }
            "Подключение успешно. Модель $MODEL ответила."
        } finally {
            connection.disconnect()
        }
    }
}

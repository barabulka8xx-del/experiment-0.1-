package world.empty.app

import android.content.Context
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONArray
import org.json.JSONObject
import kotlin.coroutines.resume

@Composable
fun ExperimentScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val keyStore = remember { ApiKeyStore(context) }
    val apiKey = remember { keyStore.read() }
    val prefs = remember {
        context.getSharedPreferences("empty_world_experiment", Context.MODE_PRIVATE)
    }
    var running by remember { mutableStateOf(false) }
    var pageLoaded by remember { mutableStateOf(false) }
    var currentUrl by remember { mutableStateOf("https://www.reddit.com/") }
    var log by remember { mutableStateOf(prefs.getString("log", "") ?: "") }
    var status by remember { mutableStateOf("Эксперимент остановлен. ИИ ещё не запускался.") }
    val webView = remember {
        WebView(context).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            webChromeClient = WebChromeClient()
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String) {
                    currentUrl = url
                    pageLoaded = true
                }
            }
            loadUrl(currentUrl)
        }
    }

    fun addLog(line: String) {
        val updated = (log + "\n" + line).trim().takeLast(18000)
        log = updated
        prefs.edit().putString("log", updated).apply()
    }

    LaunchedEffect(running) {
        if (running) {
            if (apiKey.isNullOrBlank()) {
                status = "Сначала подключи API-ключ Gemini на главном экране."
                running = false
            } else {
                status = "ИИ начал исследование. Можно остановить в любой момент."
                var turns = 0
                while (running && turns < 30) {
                    try {
                        if (!pageLoaded) {
                            delay(2500)
                        }
                        val pageText = suspendCancellableCoroutine<String> { continuation ->
                            webView.evaluateJavascript(
                                "(function(){return document.body ? document.body.innerText : '';})()"
                            ) { value ->
                                if (continuation.isActive) {
                                    val decoded = try { JSONArray("[$value]").getString(0) } catch (_: Exception) { value }
                                    continuation.resume(decoded)
                                }
                            }
                        }
                        val decision = ExperimentAgent.decide(apiKey, currentUrl, pageText, log)
                        val observation = decision.observation.ifBlank { "Наблюдение не добавлено." }
                        addLog("ШАГ ${turns + 1} · ${currentUrl}\n${observation}")
                        when (decision.action) {
                            "open_url" -> {
                                val target = decision.url.trim()
                                if (target.startsWith("https://") || target.startsWith("http://")) {
                                    pageLoaded = false
                                    currentUrl = target
                                    webView.post { webView.loadUrl(target) }
                                    status = "ИИ открыл страницу: $target"
                                    delay(4500)
                                } else {
                                    addLog("Система отклонила адрес: разрешены только HTTP(S).")
                                }
                            }
                            "save_note" -> {
                                if (decision.note.isNotBlank()) {
                                    prefs.edit().putString("note:$currentUrl", decision.note).apply()
                                    addLog("ПРИВАТНАЯ ЗАМЕТКА: ${decision.note}")
                                }
                                delay(1200)
                            }
                            else -> {
                                addLog("ИИ завершил текущий цикл исследования.")
                                status = "ИИ завершил исследование. Нажми «Продолжить», чтобы запустить новый цикл."
                                running = false
                            }
                        }
                        turns++
                    } catch (error: Exception) {
                        status = "Ошибка агента: ${error.message ?: "неизвестная ошибка"}"
                        addLog(status)
                        running = false
                    }
                }
                if (turns >= 30) {
                    status = "Достигнут предел 30 шагов за один запуск. Можно продолжить новым запуском."
                    running = false
                }
            }
        }
    }

    DisposableEffect(webView) {
        onDispose {
            running = false
            webView.stopLoading()
            webView.destroy()
        }
    }

    Column(Modifier.fillMaxSize().padding(12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = onBack) { Text("Назад") }
            Text("ЭКСПЕРИМЕНТ", style = MaterialTheme.typography.titleMedium)
        }
        Text("Начальное задание: исследуй открытые страницы, фиксируй наблюдения и проверяй источники. В архиве часть публичных человеческих записей датирована не позднее 12.12.2025. Сначала проверь полноту архива, даты и возможные технические объяснения. Не делай выводов заранее.")
        Spacer(Modifier.height(8.dp))
        AndroidView(factory = { webView }, modifier = Modifier.fillMaxWidth().height(190.dp))
        Spacer(Modifier.height(8.dp))
        Text(status, style = MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { running = true }, enabled = !running && !apiKey.isNullOrBlank()) {
                Text(if (log.isBlank()) "Начать эксперимент" else "Продолжить")
            }
            OutlinedButton(onClick = { running = false }, enabled = running) { Text("Остановить") }
        }
        if (apiKey.isNullOrBlank()) {
            Text("Нет сохранённого API-ключа. Вернись на главный экран и подключи Gemini.", color = MaterialTheme.colorScheme.error)
        }
        Text("Журнал действий ИИ", style = MaterialTheme.typography.titleMedium)
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
            Text(log.ifBlank { "Пока записей нет." }, style = MaterialTheme.typography.bodySmall)
        }
    }
}

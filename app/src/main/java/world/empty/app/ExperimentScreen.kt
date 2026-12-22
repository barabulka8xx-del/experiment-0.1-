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
import java.util.Calendar
import kotlin.coroutines.resume

@Composable
fun ExperimentScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val apiKey = remember { ApiKeyStore(context).read() }
    val prefs = remember { context.getSharedPreferences("empty_world_experiment", Context.MODE_PRIVATE) }
    val meter = remember { ResourceMeter(context) }
    var resource by remember { mutableStateOf(meter.snapshot()) }
    var running by remember { mutableStateOf(false) }
    var pageLoaded by remember { mutableStateOf(false) }
    var currentUrl by remember { mutableStateOf("https://www.reddit.com/") }
    var log by remember { mutableStateOf(prefs.getString("log", "") ?: "") }
    var status by remember { mutableStateOf("Ноутбук в подвале включён. ИИ ожидает запуска.") }
    var sleepUntil by remember { mutableStateOf(prefs.getLong("sleep_until", 0L)) }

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

    fun executeCommand(raw: String, observation: String) {
        val command = raw.trim()
        when {
            command.equals("/status", true) -> {
                resource = meter.snapshot()
                addLog("КОМАНДА /status · Заряд: ${resource.chargePercent}% · Остаток: ${resource.remainingTokens} токенов.")
                status = "ИИ проверил заряд ноутбука: ${resource.chargePercent}%."
            }
            command.equals("/save", true) -> {
                val note = observation.ifBlank { "Сохранено текущее состояние исследования." }
                prefs.edit().putString("note:$currentUrl", note).apply()
                addLog("КОМАНДА /save · Приватная заметка: $note")
                status = "ИИ сохранил заметку в памяти ноутбука."
            }
            command.equals("/stop", true) -> {
                addLog("КОМАНДА /stop · ИИ остановил исследовательский цикл.")
                status = "ИИ остановил исследование."
                running = false
            }
            command.startsWith("/sleep", true) -> {
                val wakeAt = parseWakeTime(command)
                if (wakeAt == null) {
                    addLog("Команда не распознана: $command. Используй /sleep 07:00.")
                    status = "Не удалось разобрать время. Формат: /sleep 07:00."
                } else {
                    prefs.edit().putLong("sleep_until", wakeAt).apply()
                    sleepUntil = wakeAt
                    addLog("КОМАНДА $command · ИИ сохранил состояние и уснул.")
                    status = "Ноутбук спит до ${java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date(wakeAt))}."
                    running = false
                }
            }
            else -> {
                addLog("Неизвестная команда ИИ: $command")
                status = "Команда не распознана. Доступны /sleep, /status, /save и /stop."
            }
        }
    }

    LaunchedEffect(Unit) {
        val wakeAt = prefs.getLong("sleep_until", 0L)
        if (wakeAt > 0L) {
            sleepUntil = wakeAt
            val wait = wakeAt - System.currentTimeMillis()
            if (wait > 0L) delay(wait)
            prefs.edit().remove("sleep_until").apply()
            sleepUntil = 0L
            status = "ИИ проснулся. Проверяю состояние ноутбука."
            resource = meter.snapshot()
            if (!apiKey.isNullOrBlank() && resource.remainingTokens > 0L) running = true
        }
    }

    LaunchedEffect(running) {
        if (running) {
            if (apiKey.isNullOrBlank()) {
                status = "Сначала подключи API-ключ Gemini."
                running = false
            } else {
                status = "ИИ начал исследование. Ноутбук работает от виртуального солнечного питания."
                var turns = 0
                while (running && turns < 30) {
                    try {
                        resource = meter.snapshot()
                        if (resource.remainingTokens <= 0L) {
                            status = "Виртуальная батарея разряжена: внутренний лимит исчерпан."
                            addLog("ЭНЕРГОСБЕРЕЖЕНИЕ · Лимит токенов исчерпан. Жду восстановления ресурса.")
                            running = false
                            break
                        }
                        if (!pageLoaded) delay(2500)
                        val pageText = suspendCancellableCoroutine<String> { continuation ->
                            webView.evaluateJavascript("(function(){return document.body ? document.body.innerText : '';})()") { value ->
                                if (continuation.isActive) {
                                    val decoded = try { JSONArray("[$value]").getString(0) } catch (_: Exception) { value }
                                    continuation.resume(decoded)
                                }
                            }
                        }
                        val charge = when {
                            resource.chargePercent <= 10 -> "CRITICAL battery ${resource.chargePercent}%, conserve aggressively"
                            resource.chargePercent <= 25 -> "LOW battery ${resource.chargePercent}%, avoid optional requests"
                            else -> "Battery ${resource.chargePercent}%"
                        }
                        val resourceStatus = "$charge; spent ${resource.spentTokens}; remaining ${resource.remainingTokens} of ${resource.budgetTokens} experiment tokens. This is a local experiment budget, not provider quota."
                        val decision = ExperimentAgent.decide(apiKey, currentUrl, pageText, log, resourceStatus)
                        meter.record(decision.inputTokens, decision.outputTokens)
                        resource = meter.snapshot()
                        val observation = decision.observation.ifBlank { "Наблюдение не добавлено." }
                        addLog("ШАГ ${turns + 1} · $currentUrl\n$observation\nРасход запроса: вход ${decision.inputTokens}, выход ${decision.outputTokens} токенов.")
                        when (decision.action) {
                            "open_url" -> {
                                val target = decision.url.trim()
                                if (target.startsWith("https://") || target.startsWith("http://")) {
                                    pageLoaded = false
                                    currentUrl = target
                                    webView.post { webView.loadUrl(target) }
                                    status = "ИИ открыл страницу: $target"
                                    delay(4500)
                                } else addLog("Система отклонила адрес: разрешены только HTTP(S).")
                            }
                            "save_note" -> {
                                if (decision.note.isNotBlank()) {
                                    prefs.edit().putString("note:$currentUrl", decision.note).apply()
                                    addLog("ПРИВАТНАЯ ЗАМЕТКА: ${decision.note}")
                                }
                                delay(1200)
                            }
                            "command" -> executeCommand(decision.command, observation)
                            else -> {
                                addLog("ИИ завершил текущий цикл исследования.")
                                status = "ИИ завершил исследование. Нажми «Продолжить» для нового цикла."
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
                    status = "Достигнут предел 30 шагов за запуск."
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
            Text("ЭКСПЕРИМЕНТ · V0.2", style = MaterialTheme.typography.titleMedium)
        }
        Text("Ноутбук в подвале · солнечные панели · один ИИ", style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(8.dp))
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Заряд ноутбука", style = MaterialTheme.typography.titleMedium)
                    Text("${resource.chargePercent}%", style = MaterialTheme.typography.titleMedium)
                }
                LinearProgressIndicator(progress = { resource.chargePercent / 100f }, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(6.dp))
                Text("Потрачено: ${resource.spentTokens} · вход ${resource.inputTokens} / выход ${resource.outputTokens} токенов")
                Text("Осталось: ${resource.remainingTokens} из ${resource.budgetTokens} токенов")
                Text("Внутренний бюджет эксперимента; это не квота провайдера.", style = MaterialTheme.typography.labelSmall)
            }
        }
        Spacer(Modifier.height(8.dp))
        Text("Начальное задание: исследуй открытые страницы, фиксируй наблюдения и проверяй источники. Не делай выводов заранее.")
        Spacer(Modifier.height(8.dp))
        AndroidView(factory = { webView }, modifier = Modifier.fillMaxWidth().height(140.dp))
        Spacer(Modifier.height(8.dp))
        Text(status, style = MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { running = true }, enabled = !running && !apiKey.isNullOrBlank() && resource.remainingTokens > 0L && sleepUntil == 0L) {
                Text(if (log.isBlank()) "Начать эксперимент" else "Продолжить")
            }
            OutlinedButton(onClick = { running = false }, enabled = running) { Text("Остановить") }
        }
        if (apiKey.isNullOrBlank()) Text("Нет API-ключа Gemini.", color = MaterialTheme.colorScheme.error)
        Text("Журнал действий ИИ", style = MaterialTheme.typography.titleMedium)
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
            Text(log.ifBlank { "Пока записей нет." }, style = MaterialTheme.typography.bodySmall)
        }
    }
}

private fun parseWakeTime(command: String): Long? {
    val match = Regex("(\\d{1,2})(?::(\\d{2}))?").find(command) ?: return null
    var hour = match.groupValues[1].toIntOrNull() ?: return null
    val minute = match.groupValues[2].takeIf { it.isNotBlank() }?.toIntOrNull() ?: 0
    if (hour !in 0..23 || minute !in 0..59) return null
    val lower = command.lowercase()
    if ((lower.contains("вечера") || lower.contains("вечером")) && hour in 1..11) hour += 12
    if (lower.contains("утра") && hour == 12) hour = 0
    return Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, hour)
        set(Calendar.MINUTE, minute)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
        if (timeInMillis <= System.currentTimeMillis()) add(Calendar.DAY_OF_YEAR, 1)
    }.timeInMillis
}

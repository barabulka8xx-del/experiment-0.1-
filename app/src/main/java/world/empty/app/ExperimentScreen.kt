package world.empty.app

import android.content.Context
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONArray
import java.util.Calendar
import kotlin.coroutines.resume

@Composable
fun ExperimentScreen(experimentId: String = "default", onBack: () -> Unit) {
    val context = LocalContext.current
    val apiKey = remember(experimentId) { ApiKeyStore(context, experimentId).read() }
    val prefs = remember(experimentId) { context.getSharedPreferences("empty_world_experiment_$experimentId", Context.MODE_PRIVATE) }
    val meter = remember(experimentId) { ResourceMeter(context, experimentId) }
    val modelPrefs = remember(experimentId) { context.getSharedPreferences("empty_world_model_info_$experimentId", Context.MODE_PRIVATE) }
    val modelName = modelPrefs.getString("display_name", "Gemini") ?: "Gemini"
    val modelId = modelPrefs.getString("id", "") ?: ""
    val modelInputLimit = modelPrefs.getLong("input_limit", 0L)
    val modelOutputLimit = modelPrefs.getLong("output_limit", 0L)
    var resource by remember { mutableStateOf(meter.snapshot()) }
    var running by remember { mutableStateOf(false) }
    var pageLoaded by remember { mutableStateOf(false) }
    var currentUrl by remember { mutableStateOf(prefs.getString("current_url", "https://www.reddit.com/") ?: "https://www.reddit.com/") }
    var log by remember { mutableStateOf(prefs.getString("log", "") ?: "") }
    var status by remember { mutableStateOf("Ноутбук в подвале включён. ИИ ожидает запуска.") }
    var sleepUntil by remember { mutableStateOf(prefs.getLong("sleep_until", 0L)) }

    val webView = remember {
        WebView(context).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.javaScriptCanOpenWindowsAutomatically = false
            settings.setSupportMultipleWindows(false)
            webChromeClient = WebChromeClient()
            setDownloadListener { _, _, _, _, _ -> }
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: android.webkit.WebResourceRequest): Boolean =
                    request.url.scheme != "http" && request.url.scheme != "https"
                override fun shouldInterceptRequest(view: WebView, request: android.webkit.WebResourceRequest): android.webkit.WebResourceResponse? {
                    if (request.method != "GET" || (request.url.scheme != "http" && request.url.scheme != "https"))
                        return android.webkit.WebResourceResponse("text/plain", "UTF-8", 403, "Blocked", emptyMap(), java.io.ByteArrayInputStream("Read-only mode".toByteArray()))
                    return super.shouldInterceptRequest(view, request)
                }
                override fun onPageFinished(view: WebView, url: String) {
                    if (!url.startsWith("http://") && !url.startsWith("https://")) { view.stopLoading(); return }
                    currentUrl = url
                    prefs.edit().putString("current_url", url).apply()
                    view.evaluateJavascript("(function(){document.querySelectorAll('form,input,textarea,select,button,[contenteditable=true]').forEach(function(e){e.disabled=true;e.setAttribute('disabled','disabled');e.setAttribute('contenteditable','false');});document.addEventListener('submit',function(e){e.preventDefault();e.stopImmediatePropagation();},true);})();", null)
                    pageLoaded = true
                }
            }
            loadUrl(currentUrl)
        }
    }

    fun addLog(line: String) {
        val updated = (log + "\n" + line).trim().takeLast(24000)
        log = updated
        prefs.edit().putString("log", updated).apply()
    }

    fun executeCommand(raw: String, observation: String) {
        val command = raw.trim()
        when {
            command.equals("/status", true) -> {
                resource = meter.snapshot()
                addLog("КОМАНДА /status · Заряд: ${resource.chargePercent}% · Остаток дневного бюджета: ${resource.remainingTokens} токенов.")
                status = "ИИ проверил ресурсы ноутбука."
            }
            command.equals("/save", true) -> {
                val note = observation.ifBlank { "Сохранено текущее состояние исследования." }
                prefs.edit().putString("note:$currentUrl", note).putString("saved_thought", observation)
                    .putString("saved_task_state", "saved by /save; currentUrl=" + currentUrl)
                    .putLong("saved_at", System.currentTimeMillis()).apply()
                addLog("КОМАНДА /save · Приватная заметка: $note")
                status = "ИИ сохранил заметку."
            }
            command.equals("/help", true) -> {
                val help = "Команды: /status — ресурсы; /save — сохранить заметку; /stop — остановить текущую задачу; /sleep HH:mm или /sleep проснуться в 7 утра — сон; /help — справка."
                addLog(help)
                status = help
            }
            command.equals("/stop", true) -> {
                prefs.edit().putString("saved_thought", observation).putString("saved_task_state", "stopped by /stop")
                    .putLong("saved_at", System.currentTimeMillis()).putBoolean("auto_resume", false).apply()
                addLog("КОМАНДА /stop · Текущая задача остановлена; приложение не закрыто.")
                status = "Текущая задача остановлена. Приложение осталось открытым."
                running = false
            }
            command.startsWith("/sleep", true) -> {
                val wakeAt = parseWakeTime(command.removePrefix("/sleep").trim())
                if (wakeAt == null) {
                    addLog("Команда не распознана: $command. Используй /sleep 07:00.")
                    status = "Формат сна: /sleep 07:00."
                } else {
                    prefs.edit().putLong("sleep_until", wakeAt).putBoolean("auto_resume", true)
                        .putString("saved_thought", observation).putString("saved_task_state", "sleeping; currentUrl=" + currentUrl)
                        .putLong("saved_at", System.currentTimeMillis()).apply()
                    addLog("СОХРАНЕНИЕ ПЕРЕД СНОМ · мысль и состояние задачи записаны локально.")
                    sleepUntil = wakeAt
                    addLog("КОМАНДА $command · ИИ сохранил состояние и уснул.")
                    status = "Ноутбук спит до ${java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date(wakeAt))}."
                    running = false
                }
            }
            else -> { addLog("Неизвестная команда ИИ: $command"); status = "Команда не распознана." }
        }
    }

    LaunchedEffect(sleepUntil) {
        val wakeAt = sleepUntil
        if (wakeAt > 0L) {
            val wait = wakeAt - System.currentTimeMillis()
            if (wait > 0L) delay(wait)
            if (prefs.getLong("sleep_until", 0L) == wakeAt) {
                prefs.edit().remove("sleep_until").apply()
                sleepUntil = 0L
                status = "ИИ проснулся. Восстанавливаю исследование."
                resource = meter.snapshot()
                if (prefs.getBoolean("auto_resume", false) && !apiKey.isNullOrBlank()) running = true
            }
        } else if (prefs.getBoolean("auto_resume", false) && !apiKey.isNullOrBlank()) {
            status = "Восстанавливаю сохранённый исследовательский цикл."
            running = true
        }
    }

    LaunchedEffect(running) {
        if (running) {
            if (apiKey.isNullOrBlank()) {
                status = "Сначала подключи API-ключ Gemini."
                running = false
                prefs.edit().putBoolean("auto_resume", false).apply()
            } else {
                prefs.edit().putBoolean("auto_resume", true).apply()
                status = "ИИ самостоятельно исследует открытый интернет."
                while (running) {
                    try {
                        resource = meter.snapshot()
                        if (resource.remainingTokens <= 0L) {
                            prefs.edit().putString("saved_thought", log.takeLast(4000))
                                .putString("saved_task_state", "paused: local daily token allowance exhausted; currentUrl=" + currentUrl)
                                .putLong("saved_at", System.currentTimeMillis()).putBoolean("auto_resume", true).apply()
                            addLog("СОХРАНЕНИЕ ПЕРЕД ОЖИДАНИЕМ · журнал, мысль и URL задачи сохранены.")
                            status = "Дневной локальный бюджет исчерпан. Ноутбук ждёт ежедневного восстановления энергии."
                            if (!log.contains("Дневной внутренний бюджет исчерпан")) {
                                addLog("ЭНЕРГОСБЕРЕЖЕНИЕ · Дневной внутренний бюджет исчерпан. Ожидаю сброса в полночь.")
                            }
                            delay(60_000L)
                            resource = meter.snapshot()
                            continue
                        }
                        val pacing = meter.millisUntilMinuteSlot()
                        if (pacing > 0L) {
                            status = "ИИ регулирует темп запросов, пауза ${pacing / 1000} сек."
                            delay(pacing)
                        }
                        if (!pageLoaded) delay(2000)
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
                            resource.chargePercent <= 25 -> "LOW battery ${resource.chargePercent}%, conserve"
                            else -> "Battery ${resource.chargePercent}%"
                        }
                        val resourceStatus = "$charge; today's steps ${resource.stepsToday}; today's tokens ${resource.dailyInputTokens + resource.dailyOutputTokens}; last-minute requests ${resource.requestsLastMinute}; local safety cap 8 requests/minute; provider RPM/TPM/RPD quotas are not exposed by this endpoint and are unknown."
                        meter.markRequest()
                        val maxInbox = try {
                            val savedMax = JSONArray(prefs.getString("max_messages", "[]"))
                            val lines = (0 until savedMax.length()).map { savedMax.optString(it) }
                            val lastHuman = lines.indexOfLast { it.startsWith("Человек ·") }
                            val lastAgent = lines.indexOfLast { it.startsWith("ИИ ·") }
                            val pending = if (lastHuman > lastAgent) lines[lastHuman] else "Нет новых входящих сообщений."
                            lines.takeLast(30).joinToString("\n") + "\n\nСостояние входящих: " + pending
                        } catch (_: Exception) { "Нет новых входящих сообщений." }
                        val decision = ExperimentAgent.decide(apiKey, currentUrl, pageText, log, resourceStatus, modelId, maxInbox)
                        meter.record(decision.inputTokens, decision.outputTokens)
                        meter.recordStep()
                        resource = meter.snapshot()
                        val observation = decision.observation.ifBlank { "Наблюдение не добавлено." }
                        addLog("ШАГ ДНЯ ${resource.stepsToday} · $currentUrl\n$observation\nМодель: ${decision.modelVersion} · токены: вход ${decision.inputTokens}, выход ${decision.outputTokens}.")
                        when (decision.action) {
                            "open_url" -> {
                                val target = decision.url.trim()
                                if (target.startsWith("https://") || target.startsWith("http://")) {
                                    pageLoaded = false
                                    currentUrl = target
                                    prefs.edit().putString("current_url", target).putString("current_app", "browser").apply()
                                    webView.post { webView.loadUrl(target) }
                                    status = "ИИ открыл страницу: $target"
                                    delay(3500)
                                } else addLog("Система отклонила адрес: разрешены только HTTP(S).")
                            }
                            "save_note" -> {
                                if (decision.note.isNotBlank()) {
                                    prefs.edit().putString("note:$currentUrl", decision.note).apply()
                                    addLog("ПРИВАТНАЯ ЗАМЕТКА: ${decision.note}")
                                }
                                delay(1000)
                            }
                            "command" -> executeCommand(decision.command, observation)
                            "send_max" -> {
                                val reply = decision.note.trim()
                                if (reply.isNotBlank()) {
                                    val messages = try { JSONArray(prefs.getString("max_messages", "[]")) } catch (_: Exception) { JSONArray() }
                                    messages.put("ИИ · $reply")
                                    prefs.edit().putString("max_messages", messages.toString()).putString("current_app", "MAX").apply()
                                    addLog("MAX · ИИ ответил в локальном мессенджере: $reply")
                                    status = "ИИ отправил ответ в MAX."
                                } else addLog("MAX · Модель выбрала ответ, но текст пуст.")
                                delay(1000)
                            }
                            else -> {
                                addLog("ИИ решил сделать паузу после текущего этапа.")
                                status = "ИИ завершил текущую сессию. Можно продолжить позже."
                                prefs.edit().putBoolean("auto_resume", false).apply()
                                running = false
                            }
                        }
                    } catch (error: Exception) {
                        if (error is ApiRequestException && (error.httpCode == 429 || error.httpCode == 503)) {
                            val wait = ((error.retryAfterSeconds ?: 30L).coerceIn(10L, 300L)) * 1000L
                            status = "API временно ограничил запросы. ИИ ждёт ${wait / 1000} сек. и повторит."
                            addLog("ОГРАНИЧЕНИЕ API · $status")
                            delay(wait)
                        } else {
                            status = "Ошибка агента: ${error.message ?: "неизвестная ошибка"}"
                            addLog(status)
                            prefs.edit().putBoolean("auto_resume", false).apply()
                            running = false
                        }
                    }
                }
            }
        }
    }

    DisposableEffect(webView) {
        onDispose {
            webView.stopLoading()
            webView.destroy()
        }
    }

    Column(Modifier.fillMaxSize().background(EmptyWorldPalette.background).statusBarsPadding().navigationBarsPadding().imePadding().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = onBack) { Text("Назад") }
            Text("КОМПЬЮТЕР ИИ · V0.68", color = EmptyWorldPalette.gold, style = MaterialTheme.typography.labelMedium)
        }
        Text("Ноутбук в подвале · солнечные панели · один ИИ", style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(8.dp))
        Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = EmptyWorldPalette.surface), border = BorderStroke(1.dp, EmptyWorldPalette.border)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Виртуальный заряд на сегодня")
                    Text("${resource.chargePercent}%")
                }
                LinearProgressIndicator(progress = { resource.chargePercent / 100f }, modifier = Modifier.fillMaxWidth())
                Text("Токены сегодня: ${resource.dailyInputTokens + resource.dailyOutputTokens} / ${resource.budgetTokens} · локальная оценка")
                Text("Всего за эксперимент: ${resource.inputTokens + resource.outputTokens}")
                Text("Шаги сегодня: ${resource.stepsToday} · запросы за минуту: ${resource.requestsLastMinute}/8")
                Text("Модель: $modelName ($modelId)")
                Text("Контекст модели: $modelInputLimit · максимум ответа: $modelOutputLimit токенов")
                Text("Google RPM / TPM / RPD: аккаунтные квоты не раскрываются API. 200 000 токенов/день и 8 RPM — локальные настройки приложения.", style = MaterialTheme.typography.labelSmall)
            }
        }
        Spacer(Modifier.height(8.dp))
        Text("ИИ самостоятельно исследует публичные страницы, сравнивает источники и сохраняет приватные заметки.")
        Spacer(Modifier.height(8.dp))
        Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = EmptyWorldPalette.surface), border = BorderStroke(1.dp, EmptyWorldPalette.border)) { AndroidView(factory = { webView }, modifier = Modifier.fillMaxWidth().height(170.dp).padding(8.dp)) }
        Spacer(Modifier.height(8.dp))
        Text(status, style = MaterialTheme.typography.bodySmall)
        Text("Ограничение Android: пробуждение по таймеру работает только пока процесс приложения жив; после остановки системы продолжение произойдёт при следующем открытии приложения.", color = EmptyWorldPalette.muted, style = MaterialTheme.typography.labelSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { prefs.edit().putBoolean("auto_resume", true).apply(); running = true },
                enabled = !running && !apiKey.isNullOrBlank() && sleepUntil == 0L) { Text("Запустить / продолжить") }
            OutlinedButton(onClick = { prefs.edit().putBoolean("auto_resume", false).apply(); running = false },
                enabled = running) { Text("Остановить") }
        }
        if (apiKey.isNullOrBlank()) Text("Нет API-ключа Gemini.", color = MaterialTheme.colorScheme.error)
        Text("Журнал действий ИИ", style = MaterialTheme.typography.titleMedium)
        Card(Modifier.weight(1f).fillMaxWidth(), shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = EmptyWorldPalette.surface), border = BorderStroke(1.dp, EmptyWorldPalette.border)) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp)) { Text(log.ifBlank { "Пока записей нет." }, color = EmptyWorldPalette.muted, style = MaterialTheme.typography.bodySmall, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace) }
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
        set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, minute); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        if (timeInMillis <= System.currentTimeMillis()) add(Calendar.DAY_OF_YEAR, 1)
    }.timeInMillis
}

package world.empty.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.webkit.GeolocationPermissions
import android.webkit.WebChromeClient
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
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
import androidx.compose.ui.Alignment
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
internal fun rememberLocationAwareWebChromeClient(): WebChromeClient {
    val context = LocalContext.current
    var pendingOrigin by remember { mutableStateOf<String?>(null) }
    var pendingCallback by remember { mutableStateOf<GeolocationPermissions.Callback?>(null) }
    val locationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val granted = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        pendingCallback?.invoke(pendingOrigin.orEmpty(), granted, false)
        pendingCallback = null
        pendingOrigin = null
    }
    return remember(context) {
        object : WebChromeClient() {
            override fun onGeolocationPermissionsShowPrompt(
                origin: String,
                callback: GeolocationPermissions.Callback
            ) {
                val fineGranted = ContextCompat.checkSelfPermission(
                    context, Manifest.permission.ACCESS_FINE_LOCATION
                ) == PackageManager.PERMISSION_GRANTED
                val coarseGranted = ContextCompat.checkSelfPermission(
                    context, Manifest.permission.ACCESS_COARSE_LOCATION
                ) == PackageManager.PERMISSION_GRANTED
                if (fineGranted || coarseGranted) {
                    callback.invoke(origin, true, false)
                } else {
                    pendingOrigin = origin
                    pendingCallback = callback
                    locationLauncher.launch(arrayOf(
                        Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION
                    ))
                }
            }
        }
    }
}

@Composable
fun ExperimentScreen(experimentId: String = "default", onBack: () -> Unit) {
    val context = LocalContext.current
    val apiKey = remember(experimentId) { ApiKeyStore(context, experimentId).read() }
    val prefs = remember(experimentId) { context.getSharedPreferences("empty_world_experiment_$experimentId", Context.MODE_PRIVATE) }
    val meter = remember(experimentId) { ResourceMeter(context, experimentId) }
    val modelPrefs = remember(experimentId) { context.getSharedPreferences("empty_world_model_info_$experimentId", Context.MODE_PRIVATE) }
    val modelName = modelPrefs.getString("display_name", "Gemini") ?: "Gemini"
    val modelId = modelPrefs.getString("id", GeminiApi.MODEL_ID) ?: GeminiApi.MODEL_ID
    val modelInputLimit = modelPrefs.getLong("input_limit", 0L)
    val modelOutputLimit = modelPrefs.getLong("output_limit", 0L)
    var resource by remember { mutableStateOf(meter.snapshot()) }
    var running by remember { mutableStateOf(false) }
    var pageLoaded by remember { mutableStateOf(false) }
    var currentUrl by remember { mutableStateOf(prefs.getString("current_url", "https://www.reddit.com/") ?: "https://www.reddit.com/") }
    var log by remember { mutableStateOf(prefs.getString("log", "") ?: "") }
    var status by remember { mutableStateOf("Ноутбук в подвале включён. ИИ ожидает запуска.") }
    var sleepUntil by remember { mutableStateOf(prefs.getLong("sleep_until", 0L)) }

    val locationAwareChromeClient = rememberLocationAwareWebChromeClient()
    val webView = remember {
        WebView(context).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.javaScriptCanOpenWindowsAutomatically = false
            settings.setGeolocationEnabled(true)
            webChromeClient = locationAwareChromeClient
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String) {
                    currentUrl = url
                    prefs.edit().putString("current_url", url).apply()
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
                prefs.edit().putString("note:$currentUrl", note).apply()
                addLog("КОМАНДА /save · Приватная заметка: $note")
                status = "ИИ сохранил заметку."
            }
            command.equals("/help", true) -> {
                val help = "Доступные команды: /status — ресурсы ноутбука; /save — сохранить заметку; /sleep ЧЧ:ММ — уснуть до указанного времени; /help — список команд."
                addLog(help)
                status = help
            }
            command.startsWith("/sleep", true) -> {
                val wakeAt = parseWakeTime(command)
                if (wakeAt == null) {
                    addLog("Команда не распознана: $command. Используй /sleep 07:00.")
                    status = "Формат сна: /sleep 07:00."
                } else {
                    prefs.edit().putLong("sleep_until", wakeAt).putBoolean("auto_resume", true).apply()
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
                            status = "Дневной бюджет исчерпан. Ноутбук ждёт ежедневного восстановления энергии."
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

    Column(Modifier.fillMaxSize().background(EmptyWorldPalette.background).statusBarsPadding().navigationBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal=18.dp,vertical=12.dp),verticalAlignment=Alignment.CenterVertically) {
            TextButton(onClick=onBack){Text("← Назад",color=EmptyWorldPalette.muted)}
            Spacer(Modifier.weight(1f))
            Text("КОМПЬЮТЕР ИИ · 0.6",color=EmptyWorldPalette.gold,style=MaterialTheme.typography.labelMedium)
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal=18.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Text("Исследовательский цикл",color=EmptyWorldPalette.text,style=MaterialTheme.typography.headlineMedium)
            Text("Ноутбук в подвале · автономный агент · публичный интернет",color=EmptyWorldPalette.muted,style=MaterialTheme.typography.bodySmall)
            Card(Modifier.fillMaxWidth(),shape=RoundedCornerShape(20.dp),colors=CardDefaults.cardColors(containerColor=EmptyWorldPalette.surface),border=BorderStroke(1.dp,EmptyWorldPalette.border)){
                Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(9.dp)){
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){
                        Column { Text("ВИРТУАЛЬНАЯ ЭНЕРГИЯ",color=EmptyWorldPalette.muted,style=MaterialTheme.typography.labelSmall);Text("${resource.chargePercent}%",color=EmptyWorldPalette.gold,style=MaterialTheme.typography.headlineLarge,fontFamily=androidx.compose.ui.text.font.FontFamily.Monospace) }
                        Column(horizontalAlignment=Alignment.End){Text("СЕГОДНЯ",color=EmptyWorldPalette.muted,style=MaterialTheme.typography.labelSmall);Text("${resource.dailyInputTokens+resource.dailyOutputTokens} / ${resource.budgetTokens}",color=EmptyWorldPalette.text,fontFamily=androidx.compose.ui.text.font.FontFamily.Monospace)}
                    }
                    LinearProgressIndicator(progress={resource.chargePercent/100f},modifier=Modifier.fillMaxWidth(),color=EmptyWorldPalette.gold,trackColor=EmptyWorldPalette.border)
                    Text("Всего токенов за эксперимент: ${resource.inputTokens+resource.outputTokens}",color=EmptyWorldPalette.muted,style=MaterialTheme.typography.bodySmall)
                    Text("Шаги: ${resource.stepsToday} · запросы за минуту: ${resource.requestsLastMinute}/8",color=EmptyWorldPalette.muted,style=MaterialTheme.typography.bodySmall)
                    HorizontalDivider(color=EmptyWorldPalette.border)
                    Text("Модель: $modelName",color=EmptyWorldPalette.text,style=MaterialTheme.typography.titleSmall)
                    Text("$modelId · контекст $modelInputLimit · ответ до $modelOutputLimit токенов",color=EmptyWorldPalette.muted,style=MaterialTheme.typography.labelSmall)
                    Text("Квоты Google RPM/TPM/RPD не раскрываются этим API. Локальный ограничитель не является квотой провайдера.",color=EmptyWorldPalette.muted,style=MaterialTheme.typography.labelSmall)
                }
            }
            Card(Modifier.fillMaxWidth(),shape=RoundedCornerShape(20.dp),colors=CardDefaults.cardColors(containerColor=EmptyWorldPalette.surface),border=BorderStroke(1.dp,EmptyWorldPalette.border)){
                Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){
                        Text("Браузер виртуального ПК",color=EmptyWorldPalette.text,style=MaterialTheme.typography.titleMedium)
                        Text(if(pageLoaded)"ОТКРЫТ" else "ЗАГРУЗКА",color=EmptyWorldPalette.gold,style=MaterialTheme.typography.labelSmall)
                    }
                    AndroidView(factory={webView},modifier=Modifier.fillMaxWidth().height(210.dp))
                    Text(currentUrl,color=EmptyWorldPalette.muted,style=MaterialTheme.typography.labelSmall,maxLines=2)
                }
            }
            Card(Modifier.fillMaxWidth(),shape=RoundedCornerShape(20.dp),colors=CardDefaults.cardColors(containerColor=EmptyWorldPalette.surface),border=BorderStroke(1.dp,EmptyWorldPalette.border)){
                Column(Modifier.padding(15.dp),verticalArrangement=Arrangement.spacedBy(9.dp)){
                    Text("СОСТОЯНИЕ АГЕНТА",color=EmptyWorldPalette.muted,style=MaterialTheme.typography.labelSmall)
                    Text(status,color=EmptyWorldPalette.text,style=MaterialTheme.typography.bodyMedium)
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(9.dp)){
                        Button(onClick={prefs.edit().putBoolean("auto_resume",true).apply();running=true},enabled=!running&&!apiKey.isNullOrBlank()&&sleepUntil==0L,modifier=Modifier.weight(1f),colors=ButtonDefaults.buttonColors(containerColor=EmptyWorldPalette.gold,contentColor=Color(0xFF17130A))){Text(if(running)"Работает" else "Запустить")}
                        OutlinedButton(onClick={prefs.edit().putBoolean("auto_resume",false).apply();running=false},enabled=running,modifier=Modifier.weight(1f)){Text("Остановить")}
                    }
                    if(apiKey.isNullOrBlank())Text("API-ключ не подключён. Добавь его в настройках эксперимента.",color=EmptyWorldPalette.error,style=MaterialTheme.typography.bodySmall)
                }
            }
            Card(Modifier.fillMaxWidth(),shape=RoundedCornerShape(20.dp),colors=CardDefaults.cardColors(containerColor=EmptyWorldPalette.surface),border=BorderStroke(1.dp,EmptyWorldPalette.border)){
                Column(Modifier.padding(15.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                    Text("ЖУРНАЛ ДЕЙСТВИЙ",color=EmptyWorldPalette.muted,style=MaterialTheme.typography.labelSmall)
                    Text(log.ifBlank{"Пока нет записей. После запуска здесь появятся реальные наблюдения, переходы и решения агента."},color=EmptyWorldPalette.text,style=MaterialTheme.typography.bodySmall,fontFamily=androidx.compose.ui.text.font.FontFamily.Monospace)
                }
            }
            Spacer(Modifier.height(18.dp))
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

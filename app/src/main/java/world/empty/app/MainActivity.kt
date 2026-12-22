package world.empty.app

import android.os.Bundle
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import kotlinx.coroutines.launch
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = filesDir.resolve("empty-world")
        root.mkdirs()
        val budget = StorageBudget(root)
        setContent {
            MaterialTheme {
                var browserOpen by remember { mutableStateOf(false) }
                var linuxOpen by remember { mutableStateOf(false) }
                var experimentOpen by remember { mutableStateOf(false) }
                var profileOpen by remember { mutableStateOf(false) }
                var maxOpen by remember { mutableStateOf(false) }
                var messengerOpen by remember { mutableStateOf(false) }
                Surface(Modifier.fillMaxSize()) {
                    if (profileOpen) {
                        ProfileScreen(onBack = { profileOpen = false })
                    } else if (maxOpen) {
                        MaxSimulatorScreen(onBack = { maxOpen = false })
                    } else if (messengerOpen) {
                        MessengerScreen(onBack = { messengerOpen = false })
                    } else if (linuxOpen) {
                        LinuxScreen(onBack = { linuxOpen = false })
                    } else if (experimentOpen) {
                        ExperimentScreen(onBack = { experimentOpen = false })
                    } else if (browserOpen) {
                        BrowserScreen(onBack = { browserOpen = false })
                    } else {
                        SetupScreen(
                            usedBytes = budget.usedBytes(),
                            limitBytes = budget.limitBytes(),
                            onOpenBrowser = { browserOpen = true },
                            onOpenLinux = { linuxOpen = true },
                            onStartExperiment = { experimentOpen = true },
                            onOpenProfile = { profileOpen = true },
                            onOpenMax = { maxOpen = true },
                            onOpenMessenger = { messengerOpen = true }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SetupScreen(
    usedBytes: Long,
    limitBytes: Long,
    onOpenBrowser: () -> Unit,
    onOpenLinux: () -> Unit,
    onStartExperiment: () -> Unit,
    onOpenProfile: () -> Unit,
    onOpenMax: () -> Unit,
    onOpenMessenger: () -> Unit
) {
    val context = LocalContext.current
    val keyStore = remember { ApiKeyStore(context) }
    val linux = remember { LinuxEnvironment(context) }
    val readiness = linux.readinessReport()
    val canStart = readiness.contains("Можно запускать")
    val scope = rememberCoroutineScope()
    var token by remember { mutableStateOf("") }
    var message by remember {
        mutableStateOf(
            if (keyStore.hasKey()) "API-ключ сохранён в Android Keystore. Можно проверить его повторно или заменить."
            else "Выберите Gemini 3.5 Flash и введите API-ключ Google AI Studio."
        )
    }
    var isChecking by remember { mutableStateOf(false) }
    var apiConnected by remember { mutableStateOf(keyStore.hasKey()) }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Text("EMPTY WORLD", style = MaterialTheme.typography.headlineLarge)
        Spacer(Modifier.height(8.dp))
        Text("Версия 0.45 · один ИИ · Gemini · Debian Linux")
        Spacer(Modifier.height(24.dp))
        Text("Провайдер ИИ", style = MaterialTheme.typography.labelLarge)
        Text("Google Gemini · gemini-3.5-flash", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = token,
            onValueChange = { token = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(if (apiConnected) "Новый API-ключ (для замены)" else "API-ключ Google AI Studio") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
        )
        Spacer(Modifier.height(12.dp))
        Button(
            onClick = {
                scope.launch {
                    isChecking = true
                    message = "Проверяем ключ через запрос к Gemini…"
                    try {
                        val result = GeminiApi.validate(token.trim())
                        keyStore.save(token.trim())
                        context.getSharedPreferences("empty_world_model_info", android.content.Context.MODE_PRIVATE).edit()
                            .putString("id", result.id).putString("display_name", result.displayName)
                            .putLong("input_limit", result.inputTokenLimit).putLong("output_limit", result.outputTokenLimit)
                            .putString("version", result.version).apply()
                        token = ""
                        apiConnected = true
                        message = "Подключено: " + result.displayName + " (" + result.id + "). Контекст: " + result.inputTokenLimit + ", максимум ответа: " + result.outputTokenLimit + " токенов. Ключ сохранён на устройстве."
                    } catch (error: Exception) {
                        message = error.message ?: "Не удалось подключиться. Проверьте интернет и API-ключ."
                    } finally {
                        isChecking = false
                    }
                }
            },
            enabled = token.isNotBlank() && !isChecking,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(if (isChecking) "Проверка…" else "Проверить API и сохранить")
        }
        if (apiConnected) {
            Spacer(Modifier.height(6.dp))
            OutlinedButton(
                onClick = {
                    keyStore.clear()
                    apiConnected = false
                    message = "Сохранённый API-ключ удалён с устройства."
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("Удалить сохранённый API-ключ") }
        }
        Spacer(Modifier.height(8.dp))
        Text(message, style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(20.dp))
        if (!canStart) {
            Text("Перед запуском установите базовую Linux-среду и подключите интернет.\n$readiness",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        Button(onClick = onStartExperiment, enabled = apiConnected && canStart, modifier = Modifier.fillMaxWidth()) {
            Text("Начать эксперимент")
        }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = onOpenBrowser, modifier = Modifier.fillMaxWidth()) {
            Text("Открыть браузер вручную")
        }
        Spacer(Modifier.height(10.dp))
        OutlinedButton(onClick = onOpenLinux, modifier = Modifier.fillMaxWidth()) {
            Text("Открыть локальный Linux (Debian)")
        }
        OutlinedButton(onClick = onOpenProfile, modifier = Modifier.fillMaxWidth()) { Text("Профиль · Linux-инструменты") }
        OutlinedButton(onClick = onOpenMax, modifier = Modifier.fillMaxWidth()) { Text("MAX · симулятор") }
        OutlinedButton(onClick = onOpenMessenger, modifier = Modifier.fillMaxWidth()) { Text("Мессенджер") }
        Spacer(Modifier.height(18.dp))
        Text("Хранилище EMPTY WORLD")
        Text(
            "${formatGiB(usedBytes)} ГБ из ${formatGiB(limitBytes)} ГБ",
            style = MaterialTheme.typography.titleMedium
        )
        Text(
            "Лимит относится к файлам эксперимента, а не ко всему хранилищу телефона.",
            style = MaterialTheme.typography.bodySmall
        )
    }
}

@Composable
private fun BrowserScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val preferences = remember {
        context.getSharedPreferences("empty_world_experiment", android.content.Context.MODE_PRIVATE)
    }
    var address by remember { mutableStateOf("https://www.reddit.com") }
    var currentUrl by remember { mutableStateOf("https://www.reddit.com") }
    var note by remember { mutableStateOf("") }
    var savedNote by remember { mutableStateOf(preferences.getString("note:https://www.reddit.com", "") ?: "") }
    var pageTitle by remember { mutableStateOf("Настоящий браузер") }

    val webView = remember {
        WebView(context).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.javaScriptCanOpenWindowsAutomatically = false
            webChromeClient = WebChromeClient()
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String) {
                    currentUrl = url
                    address = url
                    pageTitle = view.title ?: url
                    savedNote = preferences.getString("note:$url", "") ?: ""
                }
            }
            loadUrl("https://www.reddit.com")
        }
    }

    Column(Modifier.fillMaxSize().padding(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = onBack) { Text("Назад") }
            Text("Браузер EMPTY WORLD", style = MaterialTheme.typography.titleMedium)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(
                value = address,
                onValueChange = { address = it },
                modifier = Modifier.weight(1f),
                singleLine = true,
                label = { Text("Адрес сайта") }
            )
            Button(onClick = {
                val target = if (address.startsWith("http://") || address.startsWith("https://")) {
                    address
                } else {
                    "https://$address"
                }
                webView.loadUrl(target)
            }) { Text("Перейти") }
        }
        Text(pageTitle, style = MaterialTheme.typography.labelSmall, maxLines = 1)
        AndroidView(
            factory = { webView },
            modifier = Modifier.weight(1f).fillMaxWidth()
        )
        if (savedNote.isNotBlank()) {
            Column(
                Modifier.fillMaxWidth()
                    .background(Color(0xFFFFE8E8))
                    .padding(10.dp)
            ) {
                Text("ПРИВАТНАЯ ЗАМЕТКА EMPTY WORLD", color = Color(0xFFB00020))
                Text(savedNote, color = Color(0xFF8B0015))
                Text("Видна только внутри эксперимента · на сайт не отправлена",
                    color = Color(0xFF8B0015), style = MaterialTheme.typography.labelSmall)
            }
        }
        OutlinedTextField(
            value = note,
            onValueChange = { note = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Личная заметка ИИ / эксперимента") },
            placeholder = { Text("Например: Кто-то это читает?") },
            minLines = 2
        )
        Button(
            onClick = {
                if (note.isNotBlank()) {
                    preferences.edit().putString("note:$currentUrl", note.trim()).apply()
                    savedNote = note.trim()
                    note = ""
                }
            },
            enabled = note.isNotBlank(),
            modifier = Modifier.fillMaxWidth()
        ) { Text("Сохранить приватную заметку") }
    }
}

private fun formatGiB(bytes: Long): String =
    String.format("%.2f", bytes.toDouble() / (1024.0 * 1024.0 * 1024.0))

package world.empty.app

import android.os.Bundle
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.AnimatedContent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

private val EwBg = Color(0xFF0B0D10)
private val EwCard = Color(0xFF14181F)
private val EwSelected = Color(0xFF1A2029)
private val EwAmber = Color(0xFFFFB020)
private val EwBorder = Color(0x12FFFFFF)
private val EwText = Color(0xFFF0F4F8)
private val EwMuted = Color(0xFF8B949E)
private val EwWarn = Color(0xFFFFB020)
private val EwOk = Color(0xFF00E5FF)
private val EwError = Color(0xFFFF4D5E)

private enum class MainTab { EXPERIMENT, SETTINGS }
private enum class ExperimentView { PC, CHAT, MAX, JOURNAL }
private data class UiState(
    val setupStep: Int = 0,
    val agentConsole: Boolean = false,
    val profile: String = "minimal",
    val extras: Set<String> = emptySet(),
    val tab: MainTab = MainTab.EXPERIMENT,
    val experimentView: ExperimentView = ExperimentView.PC,
    val sender: String = "Человек",
    val draft: String = "",
    val chatBusy: Boolean = false,
    val messages: List<String> = emptyList(),
    val maxMessages: List<String> = emptyList(),
    val apiKey: String = "",
    val apiVisible: Boolean = false,
    val apiMessage: String = "",
    val apiBusy: Boolean = false,
    val installBusy: Boolean = false,
    val installProgress: String = "Ожидание",
    val installPercent: Int = 0,
    val extraBusy: Boolean = false,
    val extraMessage: String = "",
    val readiness: String = "",
    val selectedModel: String = ""
)

private class UiStateStore {
    val state = MutableStateFlow(UiState())
    fun change(block: (UiState) -> UiState) = state.update(block)
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.rgb(11, 13, 16)
        window.navigationBarColor = android.graphics.Color.rgb(11, 13, 16)
        window.decorView.systemUiVisibility = 0
        val root = File(filesDir, "empty-world").apply { mkdirs() }
        val budget = StorageBudget(root, listOf(cacheDir))
        setContent {
            val store = remember { UiStateStore() }
            val state by store.state.collectAsState()
            val context = androidx.compose.ui.platform.LocalContext.current
            val scope = rememberCoroutineScope()
            val registry = remember { ExperimentRegistry(context) }
            var activeExperimentId by remember { mutableStateOf("") }
            var experiments by remember { mutableStateOf(registry.all()) }
            var homeSettings by remember { mutableStateOf(false) }
            var homeBusy by remember { mutableStateOf(false) }
            var homeMessage by remember { mutableStateOf("") }
            val experimentKey = activeExperimentId.ifBlank { "default" }
            val linux = remember(experimentKey) { LinuxEnvironment(context, experimentKey) }
            val keyStore = remember(experimentKey) { ApiKeyStore(context, experimentKey) }
            val prefs = remember(experimentKey) { context.getSharedPreferences("empty_world_experiment_$experimentKey", 0) }
            val modelPrefs = remember(experimentKey) { context.getSharedPreferences("empty_world_model_info_$experimentKey", 0) }
            val baseProfileReady = linux.isInstalled() && (prefs.contains("linux_profile") || prefs.getBoolean("setup_complete", false))

            LaunchedEffect(activeExperimentId) {
                if (activeExperimentId.isBlank()) return@LaunchedEffect
                val saved = try {
                    val arr = org.json.JSONArray(prefs.getString("messages", "[]"))
                    (0 until arr.length()).map { arr.optString(it) }
                } catch (_: Exception) { emptyList() }
                store.change { it.copy(messages = saved, readiness = linux.readinessReport(), selectedModel = modelPrefs.getString("id", it.selectedModel) ?: it.selectedModel,
                    apiMessage = if (keyStore.hasKey()) "API-ключ уже сохранён в Android Keystore." else "Подключите API для запуска одного ИИ.") }
                if (linux.isInstalled() && prefs.getBoolean("setup_complete", false) && !prefs.contains("linux_profile")) {
                    prefs.edit().putString("linux_profile", "legacy").apply()
                }
                val baseReady = linux.isInstalled() && (prefs.contains("linux_profile") || prefs.getBoolean("setup_complete", false))
                if (baseReady) {
                    val complete = prefs.getBoolean("setup_complete", false)
                    val seenCurrentSetup = prefs.getInt("setup_flow_version", 0) >= 69
                    // Existing pre-0.69 installs get the three-screen setup once after upgrading.
                    // The already-installed Debian rootfs is reused; subsequent launches skip it.
                    store.change { it.copy(setupStep = if (!seenCurrentSetup) 0 else if (complete) 3 else 1) }
                }
            }

            EmptyWorldTheme {
                Surface(
                    Modifier.fillMaxSize().background(
                        androidx.compose.ui.graphics.Brush.verticalGradient(
                            listOf(EwBg, EwBg, EwBg)
                        )
                    ),
                    color = Color.Transparent
                ) {
                    if (activeExperimentId.isBlank()) {
                        ExperimentHome(
                            experiments = experiments,
                            activeTab = !homeSettings,
                            busy = homeBusy,
                            message = homeMessage,
                            onSettings = { homeSettings = true },
                            onExperiments = { homeSettings = false },
                            onSelect = { item ->
                                activeExperimentId = item.id
                                homeSettings = false
                                val selectedLinux = LinuxEnvironment(context, item.id)
                                val selectedPrefs = context.getSharedPreferences("empty_world_experiment_${item.id}", 0)
                                val complete = selectedPrefs.getBoolean("setup_complete", false)
                                val baseReady = selectedLinux.isInstalled() && (selectedPrefs.contains("linux_profile") || complete)
                                val seenCurrentSetup = selectedPrefs.getInt("setup_flow_version", 0) >= 69
                                store.change { it.copy(setupStep = if (!seenCurrentSetup) 0 else if (baseReady) { if (complete) 3 else 1 } else 0, tab = MainTab.EXPERIMENT, selectedModel = item.modelId) }
                            },
                            onCreate = { name, token, modelId ->
                                scope.launch {
                                    homeBusy = true
                                    homeMessage = "Проверяем API и модель…"
                                    try {
                                        val info = GeminiApi.validate(token, modelId.trim())
                                        val record = registry.add(name, info.id)
                                        ApiKeyStore(context, record.id).save(token)
                                        context.getSharedPreferences("empty_world_model_info_${record.id}", 0).edit()
                                            .putString("id", info.id).putString("display_name", info.displayName)
                                            .putLong("input_limit", info.inputTokenLimit).putLong("output_limit", info.outputTokenLimit)
                                            .putString("version", info.version).apply()
                                        experiments = registry.all()
                                        activeExperimentId = record.id
                                        homeSettings = false
                                        homeMessage = ""
                                        store.change { it.copy(setupStep = 0, selectedModel = info.id, apiMessage = "API подключён: ${info.displayName}") }
                                    } catch (error: Exception) {
                                        homeMessage = "Не удалось создать эксперимент: ${error.message ?: "ошибка API"}"
                                    } finally { homeBusy = false }
                                }
                            }
                        )
                    } else if (state.setupStep < 3) {
                        SetupWizard(
                            state = state,
                            onProfile = { v -> store.change { it.copy(profile = v) } },
                            onStep = { v -> store.change { it.copy(setupStep = v) } },
                            onInstall = {
                                scope.launch {
                                    store.change { it.copy(installBusy = true, installProgress = "Подготовка Debian…", installPercent = 0) }
                                    try {
                                        if (linux.isInstalled()) {
                                            if (!prefs.contains("linux_profile") && !prefs.getBoolean("setup_complete", false)) {
                                                val recoveryPackages = basePackages(state.profile)
                                                withContext(Dispatchers.IO) { linux.installPackages(recoveryPackages) }
                                                prefs.edit().putString("linux_profile", state.profile).apply()
                                            }
                                            store.change { it.copy(installBusy = false, setupStep = 1, installProgress = "Существующий Debian использован; повторная загрузка не требуется.") }
                                            return@launch
                                        }
                                        linux.install { msg ->
                                            store.change { old -> old.copy(installProgress = msg,
                                                installPercent = Regex("(\\d+)%").find(msg)?.groupValues?.get(1)?.toIntOrNull() ?: old.installPercent) }
                                        }
                                        val pkgs = basePackages(state.profile)
                                        withContext(Dispatchers.IO) { linux.installPackages(pkgs) }
                                        prefs.edit().putString("linux_profile", state.profile).apply()
                                        store.change { it.copy(installBusy = false, setupStep = 1, installProgress = "Базовый комплект установлен.") }
                                    } catch (e: Exception) {
                                        store.change { it.copy(installBusy = false, installProgress = "Ошибка: ${e.message ?: "неизвестно"}") }
                                    }
                                }
                            },
                            onToggleExtra = { pkg -> store.change { it.copy(extras = if (pkg in it.extras) it.extras - pkg else it.extras + pkg, extraMessage = "") } },
                            onPreviewExtras = {
                                val selected = state.extras.toList()
                                if (selected.isNotEmpty()) scope.launch {
                                    store.change { it.copy(extraBusy = true, extraMessage = "APT dry-run: рассчитываем зависимости и объём…") }
                                    try {
                                        val packagesToPreview = selected.flatMap { if (it == "nano") listOf("nano", "vim") else listOf(it) }
                                        val result = linux.previewInstallPackages(packagesToPreview)
                                        store.change { it.copy(extraBusy = false, extraMessage = "ПРЕДВАРИТЕЛЬНЫЙ РАСЧЁТ APT\n" + result.takeLast(2400)) }
                                    } catch (e: Exception) {
                                        store.change { it.copy(extraBusy = false, extraMessage = "Ошибка APT dry-run: " + (e.message ?: "неизвестно")) }
                                    }
                                }
                            },
                            onInstallExtras = {
                                val selected = state.extras.toList()
                                if (selected.isEmpty()) store.change { it.copy(setupStep = 2, readiness = linux.readinessReport()) }
                                else scope.launch {
                                    store.change { it.copy(extraBusy = true, extraMessage = "Установка выбранных пакетов…") }
                                    try {
                                        val packagesToInstall = selected.flatMap { if (it == "nano") listOf("nano", "vim") else listOf(it) }
                                        val result = linux.installPackages(packagesToInstall)
                                        store.change { it.copy(extraBusy = false, extraMessage = result.takeLast(1600), setupStep = 2, readiness = linux.readinessReport()) }
                                    } catch (e: Exception) {
                                        store.change { it.copy(extraBusy = false, extraMessage = "Ошибка: ${e.message}") }
                                    }
                                }
                            },
                            onRefresh = { store.change { it.copy(readiness = linux.readinessReport()) } },
                            onStart = {
                                prefs.edit().putBoolean("setup_complete", true).putBoolean("setup_materials_seen", true)
                                    .putInt("setup_flow_version", 69)
                                    .putString("linux_profile", prefs.getString("linux_profile", state.profile) ?: state.profile).apply()
                                store.change { it.copy(setupStep = 3, tab = MainTab.EXPERIMENT) }
                            },
                            onRetry = { store.change { it.copy(setupStep = 0) } },
                            linuxInstalled = baseProfileReady
                        )
                    } else if (state.agentConsole) {
                        ExperimentScreen(experimentId = activeExperimentId, onBack = { store.change { it.copy(agentConsole = false) } })
                    } else {
                        MainShell(
                            experimentId = activeExperimentId,
                            state = state,
                            usedBytes = budget.usedBytes(),
                            limitBytes = budget.limitBytes(),
                            onTab = { tab -> if (tab == MainTab.EXPERIMENT) { activeExperimentId = ""; experiments = registry.all(); homeSettings = false } else store.change { it.copy(tab = tab) } },
                            onView = { view ->
                                if (view == ExperimentView.MAX) {
                                    val savedMax = try {
                                        val arr = org.json.JSONArray(prefs.getString("max_messages", "[]"))
                                        (0 until arr.length()).map { arr.optString(it) }
                                    } catch (_: Exception) { emptyList() }
                                    store.change { it.copy(experimentView = view, maxMessages = savedMax) }
                                } else store.change { it.copy(experimentView = view) }
                            },
                            onDraft = { v -> store.change { it.copy(draft = v) } },
                            onSender = { v -> store.change { it.copy(sender = v) } },
                            onSend = {
                                val sender = state.sender
                                val line = "$sender · ${state.draft.trim()}"
                                val next = state.messages + line
                                prefs.edit().putString("messages", org.json.JSONArray(next).toString()).apply()
                                store.change { it.copy(messages = next, draft = "", chatBusy = sender == "Человек" && keyStore.hasKey()) }
                                if (sender == "Человек") {
                                    val apiKey = keyStore.read()
                                    if (apiKey.isNullOrBlank()) {
                                        val updated = next + "Система · Подключите API-ключ в Настройках, чтобы получить ответ ИИ."
                                        prefs.edit().putString("messages", org.json.JSONArray(updated).toString()).apply()
                                        store.change { it.copy(messages = updated, chatBusy = false) }
                                    } else {
                                        val modelId = modelPrefs.getString("id", state.selectedModel) ?: state.selectedModel
                                        scope.launch {
                                            try {
                                                val meter = ResourceMeter(context, activeExperimentId)
                                                val pacing = meter.millisUntilMinuteSlot()
                                                if (pacing > 0L) kotlinx.coroutines.delay(pacing)
                                                meter.markRequest()
                                                val answer = GeminiApi.chat(apiKey, modelId, next)
                                                meter.record(answer.inputTokens, answer.outputTokens)
                                                val updated = next + "ИИ · " + answer.text
                                                prefs.edit().putString("messages", org.json.JSONArray(updated).toString()).apply()
                                                store.change { it.copy(messages = updated, chatBusy = false) }
                                            } catch (error: Exception) {
                                                val updated = next + "Система · Ошибка ответа ИИ: ${error.message ?: "неизвестная ошибка"}"
                                                prefs.edit().putString("messages", org.json.JSONArray(updated).toString()).apply()
                                                store.change { it.copy(messages = updated, chatBusy = false) }
                                            }
                                        }
                                    }
                                }
                            },
                            onMaxSend = {
                                val next = state.maxMessages + "${state.sender} · ${state.draft.trim()}"
                                prefs.edit().putString("max_messages", org.json.JSONArray(next).toString()).putString("current_app", "MAX").apply()
                                store.change { it.copy(maxMessages = next, draft = "") }
                            },
                            onKey = { v -> store.change { it.copy(apiKey = v) } },
                            onVisible = { v -> store.change { it.copy(apiVisible = v) } },
                            onModel = { v -> store.change { it.copy(selectedModel = v) } },
                            onCheckApi = {
                                scope.launch {
                                    store.change { it.copy(apiBusy = true, apiMessage = "Проверяем доступ к моделям Google…") }
                                    try {
                                        val enteredKey = state.apiKey.trim().ifBlank { keyStore.read().orEmpty() }
                                        val result = GeminiApi.validate(enteredKey, state.selectedModel.trim())
                                        keyStore.save(enteredKey)
                                        modelPrefs.edit().putString("id", result.id).putString("display_name", result.displayName)
                                            .putLong("input_limit", result.inputTokenLimit).putLong("output_limit", result.outputTokenLimit)
                                            .putString("version", result.version).apply()
                                        store.change { it.copy(apiKey = "", apiBusy = false, apiMessage = "Подключено: ${result.displayName} · ${result.id}. Контекст ${result.inputTokenLimit} токенов.") }
                                    } catch (e: Exception) {
                                        store.change { it.copy(apiBusy = false, apiMessage = "Проверка не пройдена: ${e.message}") }
                                    }
                                }
                            },
                            onDeleteKey = { keyStore.clear(); store.change { it.copy(apiMessage = "API-ключ удалён из защищённого хранилища.") } },
                            apiConnected = keyStore.hasKey(),
                            onRefreshReadiness = { store.change { it.copy(readiness = linux.readinessReport()) } },
                            onExtraAction = { action, pkg ->
                                scope.launch {
                                    store.change { it.copy(extraBusy = true, extraMessage = "${action}: $pkg") }
                                    try {
                                        val result = when (action) {
                                            "preview" -> linux.previewInstallPackages(if (pkg == "nano") listOf("nano", "vim") else listOf(pkg))
                                            "install" -> linux.installPackages(if (pkg == "nano") listOf("nano", "vim") else listOf(pkg))
                                            "remove" -> linux.removePackages(if (pkg == "nano") listOf("nano", "vim") else listOf(pkg))
                                            else -> linux.updatePackages()
                                        }
                                        val displayed = if (action == "preview") "APT PREVIEW:$pkg\n" + result else result
                                        store.change { it.copy(extraBusy = false, extraMessage = displayed.takeLast(2200), readiness = linux.readinessReport()) }
                                    } catch (e: Exception) {
                                        store.change { it.copy(extraBusy = false, extraMessage = "Ошибка: ${e.message}") }
                                    }
                                }
                            },
                            installedPackages = linux.installedPackages(),
                            linuxInstalled = linux.isInstalled(),
                            readiness = linux.readinessReport(),
                            onLaunchAgent = { store.change { it.copy(agentConsole = true) } },
                            onRestartSetup = { store.change { it.copy(setupStep = 0) } }
                        )
                    }
                }
            }
        }
    }
}

private fun basePackages(profile: String): List<String> = when (profile) {
    "standard" -> listOf("ca-certificates", "curl", "wget", "iproute2", "iputils-ping", "dnsutils", "procps", "unzip", "zip", "less", "file")
    "extended" -> listOf("ca-certificates", "curl", "wget", "iproute2", "iputils-ping", "dnsutils", "procps", "unzip", "zip", "less", "file", "psmisc", "lsof", "tree", "rsync", "strace")
    else -> listOf("ca-certificates", "curl", "wget", "iproute2", "iputils-ping")
}

private data class ExtraPackage(val id: String, val title: String, val description: String, val requirements: String)
private val extraCatalog = listOf(
    ExtraPackage("python3", "Python 3", "Язык Python для скриптов и автоматизации.", "Debian arm64."),
    ExtraPackage("python3-pip", "pip", "Менеджер установки Python-пакетов.", "Устанавливается отдельно от Python 3."),
    ExtraPackage("git", "Git", "Версионирование исходного кода и работа с репозиториями.", "Нужен доступ к сети для удалённых репозиториев."),
    ExtraPackage("nano", "Nano и Vim", "Текстовые редакторы в терминале.", "Устанавливаются как отдельные пакеты nano и vim."),
    ExtraPackage("build-essential", "Компиляторы C/C++", "GCC, G++, make и базовые инструменты сборки.", "Необходим дополнительный запас диска и RAM."),
    ExtraPackage("nodejs", "Node.js", "Среда выполнения JavaScript.", "Версия зависит от репозитория Debian."),
    ExtraPackage("npm", "npm", "Менеджер пакетов Node.js.", "Версия зависит от репозитория Debian."),
    ExtraPackage("htop", "htop", "Интерактивный монитор процессов.", "Устанавливается из официального Debian APT."),
    ExtraPackage("unzip", "unzip", "Распаковка ZIP-архивов.", "Дополнительный пакет Debian."),
    ExtraPackage("zip", "zip", "Создание ZIP-архивов.", "Дополнительный пакет Debian."),
    ExtraPackage("dnsutils", "Сетевые утилиты", "DNS-диагностика и проверка сетевых записей.", "Часть сетевой основы уже входит в базовые комплекты.")
)

@Composable
private fun SetupWizard(
    state: UiState, onProfile: (String) -> Unit, onStep: (Int) -> Unit, onInstall: () -> Unit,
    onToggleExtra: (String) -> Unit, onPreviewExtras: () -> Unit, onInstallExtras: () -> Unit, onRefresh: () -> Unit,
    onStart: () -> Unit, onRetry: () -> Unit, linuxInstalled: Boolean
) {
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).imePadding().padding(16.dp)) {
        Text("EMPTY WORLD", style = MaterialTheme.typography.labelLarge, color = Color(0xFF00E5FF))
        Text("${state.setupStep + 1} / 3", color = Color(0xFF00E5FF), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            repeat(3) { index -> Box(Modifier.weight(1f).height(3.dp).background(if (index <= state.setupStep) Color(0xFF00E5FF) else EwBorder, RoundedCornerShape(4.dp))) }
        }
        Spacer(Modifier.height(20.dp))
        when (state.setupStep) {
            0 -> {
                Text("1 / 3 · Обязательный базовый комплект Linux", style = MaterialTheme.typography.headlineSmall)
                Text("Шаг нельзя пропустить. Debian userspace работает поверх ядра Android через PRoot, это не полноценная ВМ.", color = EwMuted)
                Spacer(Modifier.height(18.dp))
                if (linuxInstalled) {
                    CardBox {
                        Text("Базовый комплект уже установлен", color = Color(0xFF00E5FF), style = MaterialTheme.typography.titleMedium)
                        Text("Существующая Debian-среда будет использована без повторной загрузки.", color = EwMuted)
                        Button(onClick = onInstall, modifier = Modifier.fillMaxWidth()) { Text("Продолжить к дополнительным материалам") }
                    }
                } else {
                    ProfileChoice("Минимальный", "~250 МБ", "Эксперимент запустится, но с ограничениями", state.profile == "minimal", { onProfile("minimal") },
                        listOf("Debian userspace, оболочка и базовые команды", "Пакетный менеджер, сеть и сертификаты", "Браузер остаётся на стороне Android/WebView"),
                        listOf("Нет компиляторов и крупных сред разработки", "Часть действий потребует установки пакетов"))
                    ProfileChoice("Средний", "~500 МБ", "Больше системных возможностей и инструментов", state.profile == "standard", { onProfile("standard") },
                        listOf("Всё из минимального", "Утилиты файлов, процессов, архивов и диагностики"),
                        listOf("Больше места и дольше загрузка", "Языковые среды и крупные инструменты не включены"))
                    ProfileChoice("Расширенный", "~1 ГБ", "Расширенная Linux-среда", state.profile == "extended", { onProfile("extended") },
                        listOf("Всё из среднего", "Дополнительные системные компоненты"),
                        listOf("Максимальный объём загрузки", "Инструменты разработки выбираются отдельно"))
                    Text("Размеры — целевые ориентиры, не подтверждённые замерами фактических загрузок.", color = EwMuted, style = MaterialTheme.typography.bodySmall)
                    Text("Свободно на устройстве: ${formatGiB(androidx.compose.ui.platform.LocalContext.current.filesDir.usableSpace)} ГБ", fontFamily = FontFamily.Monospace)
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = onInstall, enabled = !state.installBusy, modifier = Modifier.fillMaxWidth()) { Text(if (state.installBusy) "Установка…" else "Установить выбранный комплект") }
                    if (state.installBusy || state.installProgress != "Ожидание") {
                        Spacer(Modifier.height(8.dp)); LinearProgressIndicator({ state.installPercent / 100f }, Modifier.fillMaxWidth())
                        Text(state.installProgress, fontFamily = FontFamily.Monospace, color = EwMuted)
                    }
                }
            }
            1 -> {
                Text("2 / 3 · Дополнительные инструменты и материалы", style = MaterialTheme.typography.headlineSmall)
                Text("Выберите нужное. Все пакеты загружаются из Debian APT; можно пропустить этот шаг.", color = EwMuted)
                extraCatalog.forEach { item ->
                    CardBox {
                        Row(verticalAlignment = Alignment.Top) {
                            Checkbox(checked = item.id in state.extras, onCheckedChange = { onToggleExtra(item.id) })
                            Column(Modifier.weight(1f)) {
                                Text(item.title, style = MaterialTheme.typography.titleMedium)
                                Text(item.description, color = EwMuted, style = MaterialTheme.typography.bodySmall)
                                Text("Размер загрузки и место после установки рассчитывает APT по текущим репозиториям и зависимостям.", color = EwMuted, style = MaterialTheme.typography.labelSmall)
                                Text(item.requirements, color = EwWarn, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
                Text("Оценка выбранного объёма зависит от зависимостей APT; точный расчёт покажет установщик.", color = EwMuted, style = MaterialTheme.typography.bodySmall)
                if (state.extraMessage.isNotBlank()) Text(state.extraMessage, color = EwMuted, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelSmall)
                OutlinedButton(onClick = onPreviewExtras, enabled = state.extras.isNotEmpty() && !state.extraBusy, modifier = Modifier.fillMaxWidth()) { Text("Рассчитать размер и зависимости · APT dry-run") }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { onStep(2); onRefresh() }, enabled = !state.extraBusy, modifier = Modifier.weight(1f)) { Text("Пропустить") }
                    Button(onClick = { if (state.extras.isNotEmpty() && !state.extraMessage.startsWith("ПРЕДВАРИТЕЛЬНЫЙ РАСЧЁТ APT")) onPreviewExtras() else onInstallExtras() }, enabled = !state.extraBusy, modifier = Modifier.weight(1f)) { Text(if (state.extraBusy) "APT…" else if (state.extras.isEmpty()) "Продолжить" else if (!state.extraMessage.startsWith("ПРЕДВАРИТЕЛЬНЫЙ РАСЧЁТ APT")) "Рассчитать перед установкой" else "Подтвердить установку") }
                }
            }
            else -> {
                Text("3 / 3 · Проверка характеристик и готовности", style = MaterialTheme.typography.headlineSmall)
                val report = state.readiness.ifBlank { "Нужно исправить: обновите диагностику среды." }
                val ready = report.contains("Можно запускать")
                CardBox {
                    Text(if (ready) "● Можно запускать эксперимент" else "● Нужно исправить", color = if (ready) Color(0xFF00E5FF) else Color(0xFFFF4D5E), style = MaterialTheme.typography.titleMedium)
                    Text(report, fontFamily = FontFamily.Monospace, color = EwMuted, style = MaterialTheme.typography.bodySmall)
                }
                Button(onClick = onStart, enabled = ready, modifier = Modifier.fillMaxWidth()) { Text("Начать эксперимент") }
                OutlinedButton(onClick = onStart, modifier = Modifier.fillMaxWidth()) { Text("Пропустить проверку и открыть эксперимент") }
                OutlinedButton(onClick = onRetry, modifier = Modifier.fillMaxWidth()) { Text("Вернуться к настройке") }
                Text("Пропуск диагностики не обходит обязательную установку базового комплекта.", color = EwMuted, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun ProfileChoice(title: String, size: String, subtitle: String, selected: Boolean, onClick: () -> Unit, features: List<String>, cons: List<String>) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp).clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = if (selected) EwSelected else EwCard),
        border = androidx.compose.foundation.BorderStroke(if (selected) 1.5.dp else 1.dp, if (selected) Color(0xFF00E5FF) else EwBorder),
        elevation = CardDefaults.cardElevation(defaultElevation = if (selected) 7.dp else 1.dp)
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = selected, onClick = onClick, colors = RadioButtonDefaults.colors(selectedColor = Color(0xFF00E5FF)))
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    Text(subtitle, color = EwMuted, style = MaterialTheme.typography.bodySmall)
                }
                Text(size, fontFamily = FontFamily.Monospace, color = EwAmber)
            }
            Text("ХАРАКТЕРИСТИКИ", color = EwOk, style = MaterialTheme.typography.labelSmall)
            features.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
            Spacer(Modifier.height(6.dp))
            Text("МИНУСЫ", color = EwWarn, style = MaterialTheme.typography.labelSmall)
            cons.forEach { Text("– $it", color = EwMuted, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

@Composable
private fun MainShell(
    experimentId: String, state: UiState, usedBytes: Long, limitBytes: Long, onTab: (MainTab) -> Unit, onView: (ExperimentView) -> Unit,
    onDraft: (String) -> Unit, onSender: (String) -> Unit, onSend: () -> Unit, onMaxSend: () -> Unit,
    onKey: (String) -> Unit, onVisible: (Boolean) -> Unit, onModel: (String) -> Unit, onCheckApi: () -> Unit,
    onDeleteKey: () -> Unit, apiConnected: Boolean, onRefreshReadiness: () -> Unit,
    onExtraAction: (String, String) -> Unit, installedPackages: Set<String>, linuxInstalled: Boolean,
    readiness: String, onLaunchAgent: () -> Unit, onRestartSetup: () -> Unit
) {
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column {
                Text("EMPTY WORLD", color = Color(0xFF00E5FF), style = MaterialTheme.typography.titleMedium)
                Text(if (state.tab == MainTab.EXPERIMENT) "V0.69 · ОДИН ИИ" else "ЦЕНТР УПРАВЛЕНИЯ", color = EwMuted, style = MaterialTheme.typography.labelSmall)
            }
            if (state.tab == MainTab.EXPERIMENT) TextButton(onClick = onLaunchAgent) { Text("Цикл ИИ", color = Color(0xFF00E5FF)) }
            Text("●  ${if (linuxInstalled) "LINUX READY" else "LINUX OFF"}", color = if (linuxInstalled) EwOk else EwError, style = MaterialTheme.typography.labelSmall)
        }
        HorizontalDivider(color = EwBorder)
        Box(Modifier.weight(1f)) {
            if (state.tab == MainTab.EXPERIMENT) {
                Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp)) {
                    TelemetryPanel(experimentId)
                    Spacer(Modifier.height(12.dp))
                    ScrollableTabRow(selectedTabIndex = state.experimentView.ordinal, containerColor = EwBg, contentColor = Color(0xFF00E5FF), edgePadding = 0.dp) {
                        listOf("Экран ПК ИИ", "Чат", "MAX", "Журнал").forEachIndexed { i, title ->
                            Tab(selected = state.experimentView.ordinal == i, onClick = { onView(ExperimentView.values()[i]) }, text = { Text(title, maxLines = 1) })
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    AnimatedContent(targetState = state.experimentView, label = "experiment-view") { selectedView ->
                        when (selectedView) {
                            ExperimentView.PC -> PcObserver(experimentId)
                            ExperimentView.CHAT -> ChatPanel(state, onDraft, onSender, onSend, apiConnected)
                            ExperimentView.MAX -> MaxPanel(state, onDraft, onSender, onMaxSend)
                            ExperimentView.JOURNAL -> JournalPanel(experimentId)
                        }
                    }
                }
            } else {
                SettingsPanel(
                    experimentId, state, usedBytes, limitBytes, onKey, onVisible, onModel, onCheckApi, onDeleteKey,
                    onRefreshReadiness, onExtraAction, installedPackages, linuxInstalled, readiness, onRestartSetup
                )
            }
        }
        NavigationBar(containerColor = EwCard, contentColor = EwText, tonalElevation = 8.dp) {
            NavigationBarItem(selected = state.tab == MainTab.EXPERIMENT, onClick = { onTab(MainTab.EXPERIMENT) },
                icon = { Icon(Icons.Outlined.Science, contentDescription = null) }, label = { Text("Эксперименты") },
                colors = NavigationBarItemDefaults.colors(selectedIconColor = Color(0xFF00E5FF), selectedTextColor = Color(0xFF00E5FF),
                    indicatorColor = EwSelected, unselectedIconColor = EwMuted, unselectedTextColor = EwMuted))
            NavigationBarItem(selected = state.tab == MainTab.SETTINGS, onClick = { onTab(MainTab.SETTINGS) },
                icon = { Icon(Icons.Outlined.Settings, contentDescription = null) }, label = { Text("Меню") },
                colors = NavigationBarItemDefaults.colors(selectedIconColor = Color(0xFF00E5FF), selectedTextColor = Color(0xFF00E5FF),
                    indicatorColor = EwSelected, unselectedIconColor = EwMuted, unselectedTextColor = EwMuted))
        }
    }
}

@Composable
private fun TelemetryPanel(experimentId: String) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("empty_world_experiment_$experimentId", 0) }
    val keyStore = remember(experimentId) { ApiKeyStore(context, experimentId) }
    val meter = remember(experimentId) { ResourceMeter(context, experimentId) }
    var snapshot by remember { mutableStateOf(meter.snapshot()) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(3000); snapshot = meter.snapshot() } }
    CardBox {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Column {
                Text("АГЕНТ · ФАКТИЧЕСКИЕ ТОКЕНЫ", color = EwMuted, style = MaterialTheme.typography.labelSmall)
                Text("${snapshot.dailyInputTokens + snapshot.dailyOutputTokens} токенов", fontFamily = FontFamily.Monospace)
                Text("Остаток локального бюджета: ${snapshot.remainingTokens}", color = EwMuted, style = MaterialTheme.typography.labelSmall)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text("БАТАРЕЯ · ВИРТУАЛЬНАЯ", color = EwMuted, style = MaterialTheme.typography.labelSmall)
                Text("${snapshot.chargePercent}%", color = EwAmber, fontFamily = FontFamily.Monospace)
                val sleep = prefs.getLong("sleep_until", 0L) > System.currentTimeMillis()
                val agentState = when { sleep -> "Сон"; !keyStore.hasKey() -> "Нет API-ресурса"; snapshot.chargePercent < 20 -> "Экономия"; prefs.getBoolean("auto_resume", false) -> "Работа"; else -> "Ожидание" }
                Text("АГЕНТ · $agentState", color = EwAmber, style = MaterialTheme.typography.labelSmall)
                Text("ОБРАЗ МИРА · ОЦЕНКА", color = EwMuted, style = MaterialTheme.typography.labelSmall)
            }
        }
        LinearProgressIndicator({ snapshot.chargePercent / 100f }, Modifier.fillMaxWidth(), color = EwAmber, trackColor = EwBorder)
        Text("Запросы за минуту: ${snapshot.requestsLastMinute}/8 · шаги сегодня: ${snapshot.stepsToday}", color = EwMuted, style = MaterialTheme.typography.labelSmall)
        Text("Статус агента берётся из журнала; виртуальная батарея не является телеметрией физической солнечной панели.", color = EwMuted, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun PcObserver(experimentId: String) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("empty_world_experiment_$experimentId", 0) }
    var url by remember { mutableStateOf(prefs.getString("current_url", "https://www.reddit.com/") ?: "https://www.reddit.com/") }
    var pageTitle by remember { mutableStateOf("Публичная страница") }
    var note by remember { mutableStateOf(prefs.getString("note:$url", "") ?: "") }
    var currentApp by remember { mutableStateOf(prefs.getString("current_app", "browser") ?: "browser") }
    var maxMessages by remember { mutableStateOf(emptyList<String>()) }
    LaunchedEffect(experimentId) {
        while (true) {
            currentApp = prefs.getString("current_app", "browser") ?: "browser"
            maxMessages = try {
                val arr = org.json.JSONArray(prefs.getString("max_messages", "[]"))
                (0 until arr.length()).map { arr.optString(it) }
            } catch (_: Exception) { emptyList() }
            kotlinx.coroutines.delay(1500)
        }
    }
    val commands = prefs.getString("log", "").orEmpty().lineSequence()
        .filter { it.contains("КОМАНДА") || it.contains("/status") || it.contains("/save") || it.contains("/sleep") || it.contains("/help") }
        .toList().takeLast(4)
    LaunchedEffect(url) { note = prefs.getString("note:$url", "") ?: "" }
    val webView = remember {
        WebView(context).apply {
            settings.javaScriptEnabled = true; settings.domStorageEnabled = true
            settings.allowFileAccess = false; settings.allowContentAccess = false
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
                override fun onPageFinished(view: WebView, address: String) {
                    if (!address.startsWith("http://") && !address.startsWith("https://")) { view.stopLoading(); return }
                    url = address; pageTitle = view.title ?: address
                    prefs.edit().putString("current_url", address).putString("current_app", "browser").apply()
                    view.evaluateJavascript("(function(){document.querySelectorAll('form,input,textarea,select,button,[contenteditable=true]').forEach(function(e){e.disabled=true;e.setAttribute('disabled','disabled');e.setAttribute('contenteditable','false');});document.addEventListener('submit',function(e){e.preventDefault();e.stopImmediatePropagation();},true);})();", null)
                }
            }
            loadUrl(url)
        }
    }
    DisposableEffect(webView) { onDispose { webView.stopLoading(); webView.destroy() } }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("НОУТБУК АГЕНТА · НАБЛЮДЕНИЕ", color = EwMuted, style = MaterialTheme.typography.labelSmall)
            Text("Только просмотр", color = EwMuted, style = MaterialTheme.typography.labelSmall)
        }
        CardBox(Modifier.weight(1f).fillMaxWidth()) {
            Text("ЭКРАН МОНИТОРА", color = EwMuted, style = MaterialTheme.typography.labelSmall)
            if (currentApp == "MAX") {
                Text("MAX · МЕССЕНДЖЕР", maxLines = 1, style = MaterialTheme.typography.titleSmall, color = EwAmber)
                LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(maxMessages) { line -> CardBox { Text(line) } }
                }
                Text("Локальное приложение виртуального компьютера · входящие доступны той же модели.", color = EwMuted, style = MaterialTheme.typography.labelSmall)
            } else {
                Text(pageTitle, maxLines = 1, style = MaterialTheme.typography.titleSmall)
                AndroidView(factory = { webView }, modifier = Modifier.weight(1f).fillMaxWidth())
                Text("URL: $url", color = EwMuted, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelSmall, maxLines = 2)
            }
        }
        if (commands.isNotEmpty()) {
            CardBox {
                Text("КОМАНДЫ АГЕНТА", color = EwMuted, style = MaterialTheme.typography.labelSmall)
                commands.forEach { Text(it, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelSmall) }
            }
        }
        if (note.isNotBlank()) {
            CardBox {
                Text("ЛОКАЛЬНАЯ АННОТАЦИЯ К URL · НЕ ОТПРАВЛЕНО", color = EwError, style = MaterialTheme.typography.labelSmall)
                Text(note, color = EwError, style = MaterialTheme.typography.bodyMedium.copy(textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline))
                Text("Не отправлена на сайт.", color = EwMuted, style = MaterialTheme.typography.labelSmall)
            }
        }
        Text("Окно отображает открытую публичную страницу. Управление браузером и команды агента здесь отключены.", color = EwMuted, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun ChatPanel(state: UiState, onDraft: (String) -> Unit, onSender: (String) -> Unit, onSend: () -> Unit, apiConnected: Boolean) {
    Column(Modifier.fillMaxSize().imePadding()) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = state.sender == "Человек", onClick = { onSender("Человек") }, label = { Text("От человека") })
            FilterChip(selected = state.sender == "ИИ", onClick = { onSender("ИИ") }, label = { Text("От ИИ") })
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (state.messages.isEmpty()) item { Text("Переписка пока пуста.", color = EwMuted, style = MaterialTheme.typography.bodySmall) }
            items(state.messages) { line -> CardBox { Text(line) } }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(state.draft, onDraft, Modifier.weight(1f), placeholder = { Text("Сообщение") }, singleLine = true, enabled = !state.chatBusy)
            Spacer(Modifier.width(8.dp))
            Button(onClick = onSend, enabled = state.draft.isNotBlank() && !state.chatBusy) { Text(if (state.chatBusy) "ИИ…" else "Отправить") }
        }
        Text(if (apiConnected) "Сообщение человека отправляется выбранной моделью Gemini; переписка сохраняется локально." else "Без API чат остаётся локальным журналом; подключите ключ, чтобы ИИ отвечал.", color = EwMuted, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun MaxPanel(state: UiState, onDraft: (String) -> Unit, onSender: (String) -> Unit, onSend: () -> Unit) {
    Column(Modifier.fillMaxSize().imePadding()) {
        Text("MAX · СИМУЛЯЦИЯ", color = Color(0xFF00E5FF), style = MaterialTheme.typography.labelLarge)
        Text("Приложение MAX установлено на компьютере ИИ. Сообщения видит та же модель, которая управляет компьютером.", color = EwMuted, style = MaterialTheme.typography.bodySmall)
        Text("Все аккаунты и сообщения вымышлены. Локальная симуляция.", color = EwMuted, style = MaterialTheme.typography.labelSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = state.sender == "Человек", onClick = { onSender("Человек") }, label = { Text("От человека") })
            FilterChip(selected = state.sender == "ИИ", onClick = { onSender("ИИ") }, label = { Text("От ИИ") })
        }
        val fictionalProfiles = listOf(
            "Mira_17" to "Любит сохранять ссылки на старые статьи · профиль вымышлен",
            "north_window" to "Пишет короткие заметки о погоде и городе · профиль вымышлен",
            "byte_garden" to "Обсуждает компьютеры и открытые программы · профиль вымышлен"
        )
        val fictionalFeed = listOf(
            "Mira_17" to "Сегодня нашла старую подборку публичных научных публикаций.",
            "north_window" to "В архиве попалась фотография зимнего парка. Оставлю ссылку.",
            "byte_garden" to "Кто-нибудь пробовал собрать минимальную Debian-среду?"
        )
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            item { Text("ПРОФИЛИ · ЛОКАЛЬНЫЕ И ВЫМЫШЛЕННЫЕ", color = EwMuted, style = MaterialTheme.typography.labelSmall) }
            items(fictionalProfiles) { profile ->
                CardBox {
                    Text(profile.first, color = Color(0xFF00E5FF), style = MaterialTheme.typography.titleSmall)
                    Text(profile.second, color = EwMuted, style = MaterialTheme.typography.bodySmall)
                }
            }
            item { Text("ЛЕНТА MAX · ДЕМО-ДАННЫЕ", color = EwMuted, style = MaterialTheme.typography.labelSmall) }
            items(fictionalFeed) { post ->
                CardBox {
                    Text(post.first, color = Color(0xFF00E5FF), style = MaterialTheme.typography.labelMedium)
                    Text(post.second)
                    Text("Локальная запись · не опубликовано", color = EwMuted, style = MaterialTheme.typography.labelSmall)
                }
            }
            item { Text("ЛОКАЛЬНЫЙ ВХОДЯЩИЙ ЯЩИК", color = EwMuted, style = MaterialTheme.typography.labelSmall) }
            if (state.maxMessages.isEmpty()) item { Text("Сообщений пока нет.", color = EwMuted, style = MaterialTheme.typography.bodySmall) }
            items(state.maxMessages) { line -> CardBox { Text(line) } }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(state.draft, onDraft, Modifier.weight(1f), placeholder = { Text("Сообщение в MAX") }, singleLine = true)
            Spacer(Modifier.width(8.dp))
            Button(onClick = onSend, enabled = state.draft.isNotBlank()) { Text("Отправить") }
        }
    }
}

@Composable
private fun JournalPanel(experimentId: String) {
    val context = LocalContext.current
    val prefs = remember(experimentId) { context.getSharedPreferences("empty_world_experiment_$experimentId", 0) }
    var log by remember { mutableStateOf(prefs.getString("log", "") ?: "") }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(1500); log = prefs.getString("log", "") ?: "" } }
    Column(Modifier.fillMaxSize()) {
        Text("ХРОНОЛОГИЯ ДЕЙСТВИЙ", color = EwMuted, style = MaterialTheme.typography.labelSmall)
        CardBox(Modifier.weight(1f).fillMaxWidth()) {
            Text(log.ifBlank { "Записей пока нет. Здесь появятся посещённые URL, наблюдения, приватные заметки, команды и расход API." },
                fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun SettingsPanel(
    experimentId: String, state: UiState, usedBytes: Long, limitBytes: Long, onKey: (String) -> Unit, onVisible: (Boolean) -> Unit,
    onModel: (String) -> Unit, onCheckApi: () -> Unit, onDeleteKey: () -> Unit, onRefresh: () -> Unit,
    onExtraAction: (String, String) -> Unit, installed: Set<String>,
    linuxInstalled: Boolean, readiness: String, onRestartSetup: () -> Unit
) {
    val context = LocalContext.current
    val keyStore = remember(experimentId) { ApiKeyStore(context, experimentId) }
    val scope = rememberCoroutineScope()
    var modelOptions by remember(experimentId) { mutableStateOf(emptyList<GeminiModelInfo>()) }
    var modelMenu by remember { mutableStateOf(false) }
    var modelLookupBusy by remember { mutableStateOf(false) }
    var modelLookupMessage by remember { mutableStateOf("") }
    var menuSection by remember { mutableStateOf("Обзор") }
    val menuSections = listOf("Обзор", "AI / API", "Linux", "Хранилище", "Система")
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Меню EMPTY WORLD", style = MaterialTheme.typography.headlineSmall)
        Text("ЦЕНТР УПРАВЛЕНИЯ · ВЫБЕРИ РАЗДЕЛ", color = EwMuted, style = MaterialTheme.typography.labelSmall)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            menuSections.forEach { section ->
                FilterChip(selected = menuSection == section, onClick = { menuSection = section },
                    label = { Text(section, maxLines = 1) })
            }
        }
        if (menuSection == "Обзор" || menuSection == "AI / API") {
        Text("ПРОВАЙДЕР ИИ · GOOGLE AI STUDIO", color = EwMuted, style = MaterialTheme.typography.labelSmall)
        CardBox {
            Text("Провайдер")
            Text("Google Gemini", color = EwText)
            Text("Модель API", color = EwMuted, style = MaterialTheme.typography.labelSmall)
            OutlinedTextField(state.selectedModel, onModel, Modifier.fillMaxWidth(), singleLine = true, label = { Text("ID модели") })
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(
                    onClick = {
                        scope.launch {
                            modelLookupBusy = true
                            modelLookupMessage = "Получаем модели из Google AI Studio…"
                            try {
                                val key = state.apiKey.trim().ifBlank { keyStore.read().orEmpty() }
                                modelOptions = GeminiApi.listModels(key)
                                if (modelOptions.isEmpty()) modelLookupMessage = "API не вернул моделей с generateContent."
                                else modelLookupMessage = "Найдено доступных моделей: " + modelOptions.size
                                if (state.selectedModel !in modelOptions.map { it.id } && modelOptions.isNotEmpty()) onModel(modelOptions.first().id)
                            } catch (error: Exception) {
                                modelLookupMessage = "Ошибка списка моделей: " + (error.message ?: "неизвестная ошибка")
                            } finally { modelLookupBusy = false }
                        }
                    },
                    enabled = !modelLookupBusy && (state.apiKey.isNotBlank() || keyStore.hasKey()),
                    modifier = Modifier.weight(1f)
                ) { Text(if (modelLookupBusy) "Загрузка…" else "Обновить модели") }
                Box {
                    TextButton(onClick = { modelMenu = true }, enabled = modelOptions.isNotEmpty()) { Text("Выбрать") }
                    DropdownMenu(expanded = modelMenu, onDismissRequest = { modelMenu = false }) {
                        modelOptions.forEach { option ->
                            DropdownMenuItem(
                                text = { Column {
                                    Text(option.displayName)
                                    Text(option.id, color = EwMuted, style = MaterialTheme.typography.labelSmall)
                                } },
                                onClick = { onModel(option.id); modelMenu = false }
                            )
                        }
                    }
                }
            }
            if (modelLookupMessage.isNotBlank()) Text(modelLookupMessage, color = EwMuted, style = MaterialTheme.typography.labelSmall)
            OutlinedTextField(
                state.apiKey, onKey, Modifier.fillMaxWidth(),
                label = { Text("API-ключ Google AI Studio") }, singleLine = true,
                visualTransformation = if (state.apiVisible) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                trailingIcon = { TextButton(onClick = { onVisible(!state.apiVisible) }) { Text(if (state.apiVisible) "Скрыть" else "Показать") } }
            )
            Button(onClick = onCheckApi, enabled = (state.apiKey.isNotBlank() || keyStore.hasKey()) && !state.apiBusy, modifier = Modifier.fillMaxWidth()) {
                Text(if (state.apiBusy) "Проверка…" else "Проверить API и сохранить")
            }
            if (keyStore.hasKey()) OutlinedButton(onClick = onDeleteKey, modifier = Modifier.fillMaxWidth()) { Text("Удалить сохранённый ключ") }
            Text(state.apiMessage, color = if (state.apiMessage.contains("ошибка", true) || state.apiMessage.contains("не пройдена", true)) EwError else EwMuted, style = MaterialTheme.typography.bodySmall)
            Text("Ключ хранится зашифрованным ключом Android Keystore. Он используется транспортным слоем для API-запроса и не включается в текстовый контекст модели.", color = EwMuted, style = MaterialTheme.typography.labelSmall)
        }
        }
        if (menuSection == "Обзор" || menuSection == "Linux") {
        Text("Linux-инструменты и дополнительные материалы", color = EwMuted, style = MaterialTheme.typography.labelSmall)
        CardBox {
            Text(if (linuxInstalled) "Debian arm64 установлен" else "Linux не установлен", color = if (linuxInstalled) EwOk else EwError)
            Text("Установка, обновление и безопасное удаление пакетов из Debian APT.", color = EwMuted, style = MaterialTheme.typography.bodySmall)
            extraCatalog.forEach { item ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(item.title)
                        Text(if (item.id in installed) "Установлено" else "Не установлено", color = EwMuted, style = MaterialTheme.typography.labelSmall)
                    }
                    if (item.id in installed) TextButton(onClick = { onExtraAction("remove", item.id) }, enabled = !state.extraBusy) { Text("Удалить") }
                    else Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        TextButton(onClick = { onExtraAction("preview", item.id) }, enabled = linuxInstalled && !state.extraBusy) { Text("Расчёт") }
                        TextButton(onClick = { onExtraAction("install", item.id) },
                            enabled = linuxInstalled && !state.extraBusy && state.extraMessage.startsWith("APT PREVIEW:" + item.id)) { Text("Подтвердить") }
                    }
                }
            }
            TextButton(onClick = { onExtraAction("update", "") }, enabled = linuxInstalled && !state.extraBusy) { Text("Обновить Linux") }
            if (state.extraMessage.isNotBlank()) Text(state.extraMessage, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelSmall, color = EwMuted)
        }
        }
        if (menuSection == "Обзор" || menuSection == "Хранилище") {
        Text("ХРАНИЛИЩЕ EMPTY WORLD", color = EwMuted, style = MaterialTheme.typography.labelSmall)
        CardBox {
            Text("${formatGiB(usedBytes)} ГБ из ${formatGiB(limitBytes)} ГБ", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.titleMedium)
            LinearProgressIndicator({ (usedBytes.toFloat() / limitBytes.coerceAtLeast(1L)).coerceIn(0f, 1f) }, Modifier.fillMaxWidth(), color = EwAmber)
            Text("Это квота файлов эксперимента, а не дополнительная память телефона.", color = EwMuted, style = MaterialTheme.typography.bodySmall)
            Text("Свободно в разделе приложения: ${formatGiB(context.filesDir.usableSpace)} ГБ", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelSmall)
        }
        }
        if (menuSection == "Обзор" || menuSection == "Система") {
        Text("ДИАГНОСТИКА СРЕДЫ", color = EwMuted, style = MaterialTheme.typography.labelSmall)
        CardBox {
            Text(readiness, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = onRefresh) { Text("Обновить диагностику") }
            Text("Linux userspace работает поверх ядра Android; отдельного ядра виртуальной машины нет.", color = EwMuted, style = MaterialTheme.typography.labelSmall)
        }
        }
        OutlinedButton(onClick = onRestartSetup, modifier = Modifier.fillMaxWidth()) { Text("Открыть экраны настройки (1–3)") }
    }
}

@Composable
private fun CardBox(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Card(modifier = modifier.fillMaxWidth().padding(vertical = 4.dp).animateContentSize(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = EwCard),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, EwBorder)) {
        Column(
            Modifier.background(
                androidx.compose.ui.graphics.Brush.verticalGradient(
                    listOf(Color.White.copy(alpha = 0.045f), Color.Transparent, Color.Transparent)
                ),
                RoundedCornerShape(16.dp)
            ).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
            content = content
        )
    }
}

private fun formatGiB(bytes: Long): String = String.format(java.util.Locale.US, "%.2f", bytes.toDouble() / (1024.0 * 1024.0 * 1024.0)).replace(".", ",")

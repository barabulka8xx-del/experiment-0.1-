package world.empty.app

import android.os.Bundle
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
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

private val EwBg = Color(0xFF050505)
private val EwCard = Color(0xFF141414)
private val EwSelected = Color(0xFF211D15)
private val EwAmber = Color(0xFFC6A45A)
private val EwBorder = Color(0xFF2A2A2A)
private val EwText = Color(0xFFF4F1EA)
private val EwMuted = Color(0xFF96928A)
private val EwWarn = Color(0xFFD1A85B)
private val EwOk = Color(0xFF7EAA87)
private val EwError = Color(0xFFD47770)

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
    val selectedModel: String = GeminiApi.MODEL_ID
)

private class UiStateStore {
    val state = MutableStateFlow(UiState())
    fun change(block: (UiState) -> UiState) = state.update(block)
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.rgb(5, 5, 5)
        window.navigationBarColor = android.graphics.Color.rgb(5, 5, 5)
        window.decorView.systemUiVisibility = 0
        val root = File(filesDir, "empty-world").apply { mkdirs() }
        val budget = StorageBudget(root)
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

            LaunchedEffect(activeExperimentId) {
                if (activeExperimentId.isBlank()) return@LaunchedEffect
                val saved = try {
                    val arr = org.json.JSONArray(prefs.getString("messages", "[]"))
                    (0 until arr.length()).map { arr.optString(it) }
                } catch (_: Exception) { emptyList() }
                store.change { it.copy(messages = saved, readiness = linux.readinessReport(), selectedModel = modelPrefs.getString("id", it.selectedModel) ?: it.selectedModel,
                    apiMessage = if (keyStore.hasKey()) "API-ключ уже сохранён в Android Keystore." else "Подключите API для запуска одного ИИ.") }
                if (linux.isInstalled() && prefs.getBoolean("setup_complete", false)) {
                    store.change { it.copy(setupStep = 3) }
                }
            }

            EmptyWorldTheme {
                Surface(
                    Modifier.fillMaxSize().background(EwBg),
                    color = EwBg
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
                                val itemPrefs = context.getSharedPreferences("empty_world_experiment_${item.id}", 0)
                                val needsSetupRefresh = itemPrefs.getInt("setup_flow_version", 0) < 1
                                if (needsSetupRefresh) {
                                    itemPrefs.edit().putInt("setup_flow_version", 1).putBoolean("setup_complete", false).apply()
                                }
                                val installed = LinuxEnvironment(context, item.id).isInstalled()
                                val nextStep = if (needsSetupRefresh) 0 else if (installed && itemPrefs.getBoolean("setup_complete", false)) 3 else if (installed) 2 else 0
                                store.change { it.copy(setupStep = nextStep, tab = MainTab.EXPERIMENT, selectedModel = item.modelId) }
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
                            experimentId = activeExperimentId,
                            onProfile = { v -> store.change { it.copy(profile = v) } },
                            onStep = { v -> store.change { it.copy(setupStep = v) } },
                            onInstall = {
                                if (linux.isInstalled()) {
                                    store.change { it.copy(setupStep = 1, installBusy = false, installPercent = 100, installProgress = "Debian уже установлен. Существующая среда сохранена.") }
                                } else {
                                    store.change { it.copy(setupStep = 1, installBusy = true, installProgress = "Подготовка Debian…", installPercent = 0) }
                                    scope.launch {
                                        try {
                                            linux.install { msg ->
                                                store.change { old -> old.copy(installProgress = msg,
                                                    installPercent = Regex("(\\d+)%").find(msg)?.groupValues?.get(1)?.toIntOrNull() ?: old.installPercent) }
                                            }
                                            val pkgs = basePackages(state.profile)
                                            withContext(Dispatchers.IO) { linux.installPackages(pkgs) }
                                            store.change { it.copy(installBusy = false, setupStep = 2, installProgress = "Базовый комплект установлен.") }
                                        } catch (e: Exception) {
                                            store.change { it.copy(installBusy = false, installProgress = "Ошибка: ${e.message ?: "неизвестно"}") }
                                        }
                                    }
                                }
                            },
                            onToggleExtra = { pkg -> store.change { it.copy(extras = if (pkg in it.extras) it.extras - pkg else it.extras + pkg) } },
                            onInstallExtras = {
                                val selected = state.extras.toList()
                                if (selected.isEmpty()) {
                                    prefs.edit().putBoolean("setup_complete", true).apply()
                                    store.change { it.copy(setupStep = 3, readiness = linux.readinessReport()) }
                                }
                                else scope.launch {
                                    store.change { it.copy(setupStep = 4, extraBusy = true, extraMessage = "Подготовка APT…") }
                                    try {
                                        val packagesToInstall = selected.flatMap { if (it == "nano") listOf("nano", "vim") else listOf(it) }
                                        val result = linux.installPackages(packagesToInstall)
                                        prefs.edit().putBoolean("setup_complete", true).apply()
                                        store.change { it.copy(extraBusy = false, extraMessage = result.takeLast(1600), setupStep = 3, readiness = linux.readinessReport()) }
                                    } catch (e: Exception) {
                                        store.change { it.copy(extraBusy = false, setupStep = 2, extraMessage = "Ошибка: ${e.message}") }
                                    }
                                }
                            },
                            onRefresh = { store.change { it.copy(readiness = linux.readinessReport()) } },
                            onStart = { prefs.edit().putBoolean("setup_complete", true).apply(); store.change { it.copy(setupStep = 3, tab = MainTab.EXPERIMENT) } },
                            onRetry = { store.change { it.copy(setupStep = 0) } }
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
                                                val answer = GeminiApi.chat(apiKey, modelId, next)
                                                val updated = next + "ИИ · $answer"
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
                                            "install" -> linux.installPackages(if (pkg == "nano") listOf("nano", "vim") else listOf(pkg))
                                            "remove" -> linux.removePackages(if (pkg == "nano") listOf("nano", "vim") else listOf(pkg))
                                            else -> linux.updatePackages()
                                        }
                                        store.change { it.copy(extraBusy = false, extraMessage = result.takeLast(1800), readiness = linux.readinessReport()) }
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
    ExtraPackage("python3", "Python 3", "Язык Python для скриптов и автоматизации.", "Debian arm64; pip устанавливается отдельно."),
    ExtraPackage("git", "Git", "Версионирование исходного кода и работа с репозиториями.", "Нужен доступ к сети для удалённых репозиториев."),
    ExtraPackage("nano", "Nano и Vim", "Текстовые редакторы в терминале.", "Устанавливаются как отдельные пакеты nano и vim."),
    ExtraPackage("build-essential", "Компиляторы C/C++", "GCC, G++, make и базовые инструменты сборки.", "Необходим дополнительный запас диска и RAM."),
    ExtraPackage("nodejs", "Node.js и npm", "Среда JavaScript и менеджер пакетов.", "Версия зависит от репозитория Debian."),
    ExtraPackage("dnsutils", "Сеть и диагностика", "DNS-утилиты, ping, маршруты и диагностика.", "Часть базовых сетевых пакетов уже входит в профиль."),
    ExtraPackage("htop", "Дополнительные системные утилиты", "Монитор процессов, архиваторы и файловые инструменты.", "Устанавливается из официального Debian APT.")
)

@Composable
private fun SetupWizard(
    state: UiState, experimentId: String, onProfile: (String) -> Unit, onStep: (Int) -> Unit, onInstall: () -> Unit,
    onToggleExtra: (String) -> Unit, onInstallExtras: () -> Unit, onRefresh: () -> Unit,
    onStart: () -> Unit, onRetry: () -> Unit
) {
    val context = LocalContext.current
    val linux = remember(experimentId) { LinuxEnvironment(context, experimentId) }
    val installationFacts = remember {
        listOf(
            "Linux — семейство операционных систем на базе ядра Linux.",
            "Debian известен стабильностью и большим репозиторием пакетов.",
            "APT автоматически разрешает зависимости устанавливаемых пакетов.",
            "Android использует ядро Linux.",
            "ARM64 — 64-битная архитектура процессоров ARM.",
            "Git сохраняет историю изменений исходного кода.",
            "Python широко применяется для автоматизации.",
            "C используется при создании системного программного обеспечения.",
            "Node.js позволяет запускать JavaScript вне браузера.",
            "npm — менеджер пакетов для экосистемы JavaScript.",
            "SSH обеспечивает защищённое удалённое подключение.",
            "DNS преобразует доменные имена в IP-адреса.",
            "HTTPS защищает сетевой обмен с помощью TLS.",
            "JSON часто используется для обмена данными между приложениями.",
            "HTTP-коды сообщают результат обработки запроса.",
            "Переменная PATH помогает находить исполняемые программы.",
            "Процессы Linux имеют уникальные идентификаторы PID.",
            "Права Linux включают владельца, группу и остальных пользователей.",
            "Символические ссылки указывают на другие пути.",
            "Архив tar часто используют для упаковки файлов.",
            "Gzip сжимает данные и уменьшает размер архивов.",
            "Компилятор преобразует исходный код в исполняемую форму.",
            "Интерпретатор выполняет команды программы во время работы.",
            "Контейнеры изолируют процессы и часть системных ресурсов.",
            "Логи помогают находить причины программных ошибок.",
            "Регулярные выражения ищут текст по заданным шаблонам.",
            "Оперативная память хранит данные активных процессов.",
            "Планировщик ОС распределяет процессорное время.",
            "Пакетный менеджер упрощает установку и обновление программ.",
            "Открытый исходный код можно изучать и изменять.",
            "API задаёт правила взаимодействия между программами.",
            "Токенизация делит текст на единицы обработки языковой моделью.",
            "Контекстное окно ограничивает объём данных одного запроса ИИ.",
            "Лимиты API могут зависеть от модели и аккаунта.",
            "Тайм-аут ограничивает время ожидания сетевого ответа.",
            "Повтор запроса полезен при временных сетевых сбоях.",
            "Контрольная сумма помогает обнаружить повреждение файла.",
            "Файловая система Linux начинается с корневого каталога /.",
            "Права root предоставляют расширенный доступ к системе.",
            "Переменные окружения передают настройки запущенным программам.",
            "Сетевой интерфейс соединяет устройство с сетью.",
            "Кэширование сокращает повторную загрузку одинаковых данных.",
            "Свободное место на диске не равно свободной оперативной памяти.",
            "Процесс может создавать дочерние процессы.",
            "Сертификаты помогают проверять подлинность защищённых соединений.",
            "Тесты позволяют обнаруживать ошибки до выпуска приложения.",
            "Версионирование помогает отслеживать развитие проекта.",
            "Зависимости — библиотеки и программы, нужные другому ПО.",
            "Архитектура ARM64 широко используется в мобильных устройствах.",
            "Надёжное приложение должно корректно обрабатывать сетевые ошибки."
        )
    }
    var factIndex by remember { mutableStateOf(0) }
    LaunchedEffect(state.installBusy) {
        while (state.installBusy) {
            kotlinx.coroutines.delay(4500)
            factIndex = (factIndex + 1) % installationFacts.size
        }
    }
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("EMPTY WORLD", style = MaterialTheme.typography.labelLarge, color = EwAmber)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            repeat(3) { index -> Box(Modifier.weight(1f).height(3.dp).background(if (index <= state.setupStep) EwAmber else EwBorder, RoundedCornerShape(4.dp))) }
        }
        Spacer(Modifier.height(20.dp))
        when (state.setupStep) {
            0 -> {
                Text("Собери среду ИИ", style = MaterialTheme.typography.headlineMedium, color = EwText)
                Text("Выбери один базовый комплект. Установка Linux обязательна; дополнительные инструменты можно будет пропустить.", color = EwMuted)
                Spacer(Modifier.height(8.dp))
                ProfileChoice("Минимальный", "250 МБ", "Лёгкая среда для базовых задач", state.profile == "minimal", { onProfile("minimal") },
                    listOf("Debian ARM64 userspace", "APT, сеть, сертификаты и базовая оболочка", "curl, wget и сетевые инструменты"),
                    listOf("Без компиляторов и языковых сред", "Для разработки потребуются дополнительные пакеты"))
                ProfileChoice("Стандартный", "500 МБ", "Оптимальный баланс возможностей и размера", state.profile == "standard", { onProfile("standard") },
                    listOf("Всё из минимального комплекта", "Диагностика процессов и сети", "Архиваторы и файловые утилиты"),
                    listOf("Нет крупных сред разработки", "Занимает больше места, чем минимальный"))
                ProfileChoice("Расширенный", "1 ГБ", "Расширенная системная база", state.profile == "extended", { onProfile("extended") },
                    listOf("Всё из стандартного комплекта", "Дополнительные системные инструменты", "Расширенная диагностика и обслуживание"),
                    listOf("Требует больше диска и времени", "Инструменты разработки всё ещё выбираются отдельно"))
                Text("Указан ориентировочный размер комплекта. Фактическое место зависит от Debian, архитектуры и зависимостей APT.", color = EwMuted, style = MaterialTheme.typography.bodySmall)
                CardBox(Modifier.fillMaxWidth()) {
                    Text("ХРАНИЛИЩЕ УСТРОЙСТВА", color = EwMuted, style = MaterialTheme.typography.labelSmall)
                    Text("${formatGiB(context.filesDir.usableSpace)} ГБ доступно", color = EwText, fontFamily = FontFamily.Monospace)
                }
                Spacer(Modifier.height(12.dp))
                Button(onClick = onInstall, enabled = !state.installBusy && linux.engineAvailable(), modifier = Modifier.fillMaxWidth()) {
                    Text(if (state.installBusy) "Установка…" else "Установить комплект")
                }
                if (!linux.engineAvailable()) Text("PRoot engine отсутствует в этой сборке.", color = EwError)
                if (state.installBusy || state.installProgress != "Ожидание") {
                    Spacer(Modifier.height(8.dp)); LinearProgressIndicator({ state.installPercent / 100f }, Modifier.fillMaxWidth())
                    Text(state.installProgress, fontFamily = FontFamily.Monospace, color = EwMuted)
                }
            }
            1 -> {
                Text("Установка Linux", style = MaterialTheme.typography.headlineSmall, color = EwText)
                Text(if (linux.isInstalled()) "Debian уже установлен на устройстве. Существующая Linux-среда будет сохранена; повторное скачивание не требуется." else "Устанавливается выбранная Debian-среда. Приложение перейдёт дальше после реального завершения установки.", color = EwMuted)
                CardBox(Modifier.fillMaxWidth()) {
                    Text(when (state.profile) { "standard" -> "СТАНДАРТНЫЙ · 500 МБ"; "extended" -> "РАСШИРЕННЫЙ · 1 ГБ"; else -> "МИНИМАЛЬНЫЙ · 250 МБ" }, color = EwAmber, style = MaterialTheme.typography.labelLarge)
                    if (linux.isInstalled()) {
                        Text("УСТАНОВЛЕНО", color = EwOk, style = MaterialTheme.typography.titleLarge)
                    } else if (state.installPercent > 0) {
                        Text(state.installPercent.toString() + "%", style = MaterialTheme.typography.headlineLarge, color = EwText)
                        LinearProgressIndicator({ state.installPercent / 100f }, Modifier.fillMaxWidth(), color = EwAmber, trackColor = EwBorder)
                    } else {
                        LinearProgressIndicator(Modifier.fillMaxWidth(), color = EwAmber, trackColor = EwBorder)
                    }
                    Text(state.installProgress, color = EwText)
                    Text("Ход установки обновляется по сообщениям Linux installer. Скорость сети не показывается, если установщик не предоставляет достоверное значение.", color = EwMuted, style = MaterialTheme.typography.labelSmall)
                }
                Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFF151515))) {
                    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("ИНТЕРЕСНЫЙ ФАКТ · ${factIndex + 1}/50", color = EwAmber, style = MaterialTheme.typography.labelSmall)
                        Text(installationFacts[factIndex], color = EwText, style = MaterialTheme.typography.bodyLarge)
                    }
                }
                if (linux.isInstalled() && !state.installBusy) {
                    Button(onClick = { onStep(2) }, modifier = Modifier.fillMaxWidth()) { Text("Продолжить к дополнительным инструментам") }
                } else if (!state.installBusy && state.installProgress.startsWith("Ошибка:")) {
                    Button(onClick = onRetry, modifier = Modifier.fillMaxWidth()) { Text("Вернуться к выбору комплекта") }
                }
            }
            2 -> {
                Text("Дополнительные инструменты", style = MaterialTheme.typography.headlineSmall)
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
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = onStart, enabled = !state.extraBusy, modifier = Modifier.weight(1f).height(54.dp), shape = RoundedCornerShape(16.dp)) { Text("Пропустить") }
                    Button(onClick = onInstallExtras, enabled = !state.extraBusy, modifier = Modifier.weight(1f).height(54.dp), shape = RoundedCornerShape(16.dp)) { Text(if (state.extraBusy) "Установка…" else if (state.extras.isEmpty()) "Продолжить" else "Скачать выбранное") }
                }
            }
            4 -> {
                Text("Установка инструментов", style = MaterialTheme.typography.headlineSmall, color = EwText)
                Text("APT устанавливает выбранные пакеты и их зависимости. Не закрывайте приложение до завершения.", color = EwMuted)
                CardBox(Modifier.fillMaxWidth()) {
                    Text("DEBIAN APT · УСТАНОВКА", color = EwAmber, style = MaterialTheme.typography.labelLarge)
                    LinearProgressIndicator(Modifier.fillMaxWidth(), color = EwAmber, trackColor = EwBorder)
                    Text(state.extraMessage.ifBlank { "Ожидание установщика…" }, color = EwText, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                    Text("Прогресс и скорость не выдумываются: пакетный установщик в текущей реализации возвращает текстовый результат после завершения.", color = EwMuted, style = MaterialTheme.typography.labelSmall)
                }
            }
            else -> {
                Text("Настройка завершена", style = MaterialTheme.typography.headlineSmall)
                Text("Все обязательные этапы пройдены.", color = EwMuted)
                Button(onClick = onStart, modifier = Modifier.fillMaxWidth()) { Text("Открыть EMPTY WORLD") }
            }
        }
    }
}

@Composable
private fun ProfileChoice(title: String, size: String, subtitle: String, selected: Boolean, onClick: () -> Unit, features: List<String>, cons: List<String>) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp).clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = if (selected) Color(0xFF211D15) else Color(0xFF121212)),
        border = androidx.compose.foundation.BorderStroke(if (selected) 1.5.dp else 1.dp, if (selected) EwAmber else Color(0xFF292929))
    ) {
        Column(Modifier.padding(16.dp).heightIn(min = 150.dp, max = 235.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = selected, onClick = onClick)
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
    Column(Modifier.fillMaxSize().background(EwBg).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column {
                Text("EMPTY WORLD", color = EwAmber, style = MaterialTheme.typography.titleMedium)
                Text(if (state.tab == MainTab.EXPERIMENT) "V0.58 · ОДИН ИИ" else "СИСТЕМА И КОНФИГУРАЦИЯ", color = EwMuted, style = MaterialTheme.typography.labelSmall)
            }
            if (state.tab == MainTab.EXPERIMENT) TextButton(onClick = onLaunchAgent) { Text("Цикл ИИ", color = EwAmber) }
            Text("●  ${if (linuxInstalled) "LINUX READY" else "LINUX OFF"}", color = if (linuxInstalled) EwOk else EwError, style = MaterialTheme.typography.labelSmall)
        }
        HorizontalDivider(color = EwBorder)
        Box(Modifier.weight(1f)) {
            if (state.tab == MainTab.EXPERIMENT) {
                Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp)) {
                    TelemetryPanel(experimentId)
                    Spacer(Modifier.height(12.dp))
                    ScrollableTabRow(selectedTabIndex = state.experimentView.ordinal, containerColor = EwBg, contentColor = EwAmber, edgePadding = 0.dp) {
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
                colors = NavigationBarItemDefaults.colors(selectedIconColor = EwAmber, selectedTextColor = EwAmber,
                    indicatorColor = EwSelected, unselectedIconColor = EwMuted, unselectedTextColor = EwMuted))
            NavigationBarItem(selected = state.tab == MainTab.SETTINGS, onClick = { onTab(MainTab.SETTINGS) },
                icon = { Icon(Icons.Outlined.Settings, contentDescription = null) }, label = { Text("Настройки") },
                colors = NavigationBarItemDefaults.colors(selectedIconColor = EwAmber, selectedTextColor = EwAmber,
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
    val locationAwareChromeClient = rememberLocationAwareWebChromeClient()
    val webView = remember {
        WebView(context).apply {
            settings.javaScriptEnabled = true; settings.domStorageEnabled = true
            settings.allowFileAccess = false; settings.allowContentAccess = false
            settings.setGeolocationEnabled(true)
            webChromeClient = locationAwareChromeClient
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, address: String) {
                    url = address; pageTitle = view.title ?: address
                    prefs.edit().putString("current_url", address).putString("current_app", "browser").apply()
                }
            }
            loadUrl(url)
        }
    }
    DisposableEffect(webView) { onDispose { webView.stopLoading(); webView.destroy() } }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("НОУТБУК АГЕНТА · НАБЛЮДЕНИЕ", color = EwMuted, style = MaterialTheme.typography.labelSmall)
            Text("Только просмотр", color = EwAmber, style = MaterialTheme.typography.labelSmall)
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
                Text("ПРИВАТНАЯ ЗАМЕТКА · ЛОКАЛЬНО", color = EwError, style = MaterialTheme.typography.labelSmall)
                Text(note, color = EwError)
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
        Text("MAX · СИМУЛЯЦИЯ", color = EwAmber, style = MaterialTheme.typography.labelLarge)
        Text("Приложение MAX установлено на компьютере ИИ. Сообщения видит та же модель, которая управляет компьютером.", color = EwMuted, style = MaterialTheme.typography.bodySmall)
        Text("Все аккаунты и сообщения вымышлены. Локальная симуляция.", color = EwMuted, style = MaterialTheme.typography.labelSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = state.sender == "Человек", onClick = { onSender("Человек") }, label = { Text("От человека") })
            FilterChip(selected = state.sender == "ИИ", onClick = { onSender("ИИ") }, label = { Text("От ИИ") })
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            if (state.maxMessages.isEmpty()) item { Text("Входящих сообщений пока нет. Это локальный мессенджер компьютера ИИ.", color = EwMuted, style = MaterialTheme.typography.bodySmall) }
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
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Настройки", style = MaterialTheme.typography.headlineSmall)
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
        Text("LINUX · ДОПОЛНИТЕЛЬНЫЕ МАТЕРИАЛЫ", color = EwMuted, style = MaterialTheme.typography.labelSmall)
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
                    else TextButton(onClick = { onExtraAction("install", item.id) }, enabled = linuxInstalled && !state.extraBusy) { Text("Установить") }
                }
            }
            TextButton(onClick = { onExtraAction("update", "") }, enabled = linuxInstalled && !state.extraBusy) { Text("Обновить Linux") }
            if (state.extraMessage.isNotBlank()) Text(state.extraMessage, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelSmall, color = EwMuted)
        }
        Text("ХРАНИЛИЩЕ EMPTY WORLD", color = EwMuted, style = MaterialTheme.typography.labelSmall)
        CardBox {
            Text("${formatGiB(usedBytes)} ГБ из ${formatGiB(limitBytes)} ГБ", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.titleMedium)
            LinearProgressIndicator({ (usedBytes.toFloat() / limitBytes.coerceAtLeast(1L)).coerceIn(0f, 1f) }, Modifier.fillMaxWidth(), color = EwAmber)
            Text("Это квота файлов эксперимента, а не дополнительная память телефона.", color = EwMuted, style = MaterialTheme.typography.bodySmall)
            Text("Свободно в разделе приложения: ${formatGiB(context.filesDir.usableSpace)} ГБ", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelSmall)
        }
        Text("ДИАГНОСТИКА СРЕДЫ", color = EwMuted, style = MaterialTheme.typography.labelSmall)
        CardBox {
            Text(readiness, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = onRefresh) { Text("Обновить диагностику") }
            Text("Linux userspace работает поверх ядра Android; отдельного ядра виртуальной машины нет.", color = EwMuted, style = MaterialTheme.typography.labelSmall)
        }
        OutlinedButton(onClick = onRestartSetup, modifier = Modifier.fillMaxWidth()) { Text("Повторить первичную настройку") }
    }
}

@Composable
private fun CardBox(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Card(modifier = modifier.fillMaxWidth().padding(vertical = 4.dp).animateContentSize(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = EwCard),
        border = androidx.compose.foundation.BorderStroke(1.dp, EwBorder)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp), content = content)
    }
}

private fun formatGiB(bytes: Long): String = String.format(java.util.Locale.US, "%.2f", bytes.toDouble() / (1024.0 * 1024.0 * 1024.0)).replace(".", ",")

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
 state: UiState, experimentId: String, onProfile: (String)->Unit, onStep: (Int)->Unit, onInstall: ()->Unit,
 onToggleExtra: (String)->Unit, onInstallExtras: ()->Unit, onRefresh: ()->Unit, onStart: ()->Unit, onRetry: ()->Unit
) {
 val context=LocalContext.current
 val linux=remember(experimentId){LinuxEnvironment(context,experimentId)}
 val installed=linux.isInstalled()
 Column(Modifier.fillMaxSize().background(EwBg).statusBarsPadding().navigationBarsPadding().imePadding()
  .verticalScroll(rememberScrollState()).padding(horizontal=20.dp,vertical=18.dp),verticalArrangement=Arrangement.spacedBy(14.dp)){
  Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
   Column(Modifier.weight(1f)){Text("EMPTY WORLD",color=EwAmber,style=MaterialTheme.typography.titleMedium);Text("ПЕРВИЧНАЯ НАСТРОЙКА · V0.6",color=EwMuted,style=MaterialTheme.typography.labelSmall)}
   Text("0${state.setupStep.coerceIn(0,2)+1} / 03",color=EwAmber,fontFamily=FontFamily.Monospace)
  }
  Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
   listOf("Комплект","Linux","Инструменты").forEachIndexed{index,label->Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(7.dp)){
    Box(Modifier.fillMaxWidth().height(3.dp).background(if(index<=state.setupStep.coerceIn(0,2))EwAmber else EwBorder,RoundedCornerShape(4.dp)))
    Text(label,color=if(index==state.setupStep.coerceIn(0,2))EwText else EwMuted,style=MaterialTheme.typography.labelSmall)
   }}
  }
  when(state.setupStep){
   0->{
    Text("Подготовь компьютер ИИ",style=MaterialTheme.typography.headlineMedium,color=EwText)
    Text("Выбери обязательный базовый комплект. Debian устанавливается на устройство; дополнительные инструменты можно пропустить на следующем этапе.",color=EwMuted)
    ProfileChoice("Минимальный","≈250 МБ","Интернет, оболочка и базовые команды",state.profile=="minimal",{onProfile("minimal")},listOf("Debian ARM64","APT, сертификаты и сеть","curl, wget и базовые утилиты"),listOf("Без компиляторов и языковых сред"))
    ProfileChoice("Стандартный","≈500 МБ","Системная диагностика и работа с файлами",state.profile=="standard",{onProfile("standard")},listOf("Всё из минимального","Диагностика процессов и сети","Архиваторы и файловые утилиты"),listOf("Среды разработки выбираются отдельно"))
    ProfileChoice("Расширенный","≈1 ГБ","Более полный набор системных утилит",state.profile=="extended",{onProfile("extended")},listOf("Всё из стандартного","Расширенная диагностика","Дополнительные системные инструменты"),listOf("Занимает больше места"))
    Text("Размеры ориентировочные. Реальный объём зависит от Debian и зависимостей APT.",color=EwMuted,style=MaterialTheme.typography.labelSmall)
    CardBox{Text("ПАМЯТЬ УСТРОЙСТВА",color=EwMuted,style=MaterialTheme.typography.labelSmall);Text("${formatGiB(context.filesDir.usableSpace)} ГБ свободно в разделе приложения",color=EwText,fontFamily=FontFamily.Monospace)}
    Button(onClick=onInstall,enabled=linux.engineAvailable(),modifier=Modifier.fillMaxWidth().height(54.dp)){Text(if(installed)"Продолжить с установленным Debian" else "Установить выбранный комплект")}
    if(!linux.engineAvailable())Text("В APK отсутствует PRoot engine для этой архитектуры.",color=EwError)
   }
   1->{
    Text("Установка Linux",style=MaterialTheme.typography.headlineMedium,color=EwText)
    Text(if(installed)"Debian уже установлен. Существующая среда сохранена — повторная загрузка не выполняется." else "Устанавливается выбранный Debian-комплект. Здесь отображаются только сообщения реального установщика.",color=EwMuted)
    CardBox{
     Text("DEBIAN · ARM64 · PRoot",color=EwAmber,style=MaterialTheme.typography.labelSmall)
     Text(when(state.profile){"standard"->"СТАНДАРТНЫЙ · 500 МБ";"extended"->"РАСШИРЕННЫЙ · 1 ГБ";else->"МИНИМАЛЬНЫЙ · 250 МБ"},color=EwText,style=MaterialTheme.typography.titleMedium)
     if(installed){Text("УСТАНОВЛЕНО",color=EwOk,style=MaterialTheme.typography.headlineSmall);LinearProgressIndicator(progress={1f},modifier=Modifier.fillMaxWidth(),color=EwAmber,trackColor=EwBorder)}
     else if(state.installBusy){Text("${state.installPercent}%",color=EwText,style=MaterialTheme.typography.headlineLarge,fontFamily=FontFamily.Monospace);LinearProgressIndicator(progress={state.installPercent.coerceIn(0,100)/100f},modifier=Modifier.fillMaxWidth(),color=EwAmber,trackColor=EwBorder)}
     else Text("Ожидание установщика",color=EwMuted)
     Text(state.installProgress,color=EwText,fontFamily=FontFamily.Monospace,style=MaterialTheme.typography.bodySmall)
    }
    if(installed&&!state.installBusy)Button(onClick={onStep(2)},modifier=Modifier.fillMaxWidth().height(52.dp)){Text("Продолжить")}
    else if(!state.installBusy&&state.installProgress.startsWith("Ошибка:"))OutlinedButton(onClick=onRetry,modifier=Modifier.fillMaxWidth()){Text("Вернуться к выбору")}
   }
   2->{
    Text("Дополнительные инструменты",style=MaterialTheme.typography.headlineMedium,color=EwText)
    Text("Этот этап необязательный. Выбери пакеты, которые ИИ сможет использовать в Linux-компьютере.",color=EwMuted)
    extraCatalog.forEach{item->CardBox{Row(verticalAlignment=Alignment.CenterVertically){
     Checkbox(checked=item.id in state.extras,onCheckedChange={onToggleExtra(item.id)},colors=CheckboxDefaults.colors(checkedColor=EwAmber))
     Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)){
      Text(item.title,color=EwText,style=MaterialTheme.typography.titleMedium);Text(item.description,color=EwMuted,style=MaterialTheme.typography.bodySmall);Text(item.requirements,color=EwWarn,style=MaterialTheme.typography.labelSmall)
     }
    }}}
    if(state.extraMessage.isNotBlank())Text(state.extraMessage,color=EwMuted,fontFamily=FontFamily.Monospace,style=MaterialTheme.typography.labelSmall)
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)){
     OutlinedButton(onClick=onStart,enabled=!state.extraBusy,modifier=Modifier.weight(1f).height(52.dp)){Text("Пропустить")}
     Button(onClick=onInstallExtras,enabled=!state.extraBusy,modifier=Modifier.weight(1f).height(52.dp)){Text(if(state.extraBusy)"Установка…" else if(state.extras.isEmpty())"Продолжить" else "Установить")}
    }
   }
   4->{
    Text("Установка инструментов",style=MaterialTheme.typography.headlineMedium,color=EwText)
    CardBox{Text("DEBIAN APT",color=EwAmber,style=MaterialTheme.typography.labelSmall);LinearProgressIndicator(modifier=Modifier.fillMaxWidth(),color=EwAmber,trackColor=EwBorder);Text(state.extraMessage.ifBlank{"Ожидание APT…"},color=EwText,fontFamily=FontFamily.Monospace,style=MaterialTheme.typography.bodySmall);Text("APT сообщает результат после завершения. Процент и скорость здесь не имитируются.",color=EwMuted,style=MaterialTheme.typography.labelSmall)}
   }
   else->{Text("Настройка завершена",style=MaterialTheme.typography.headlineMedium,color=EwText);Button(onClick=onStart,modifier=Modifier.fillMaxWidth()){Text("Открыть EMPTY WORLD")}}
  }
 }
}

@Composable
private fun ProfileChoice(title:String,size:String,subtitle:String,selected:Boolean,onClick:()->Unit,features:List<String>,cons:List<String>){
 Card(modifier=Modifier.fillMaxWidth().clickable(onClick=onClick),shape=RoundedCornerShape(18.dp),
  colors=CardDefaults.cardColors(containerColor=if(selected)EwSelected else EwCard),
  border=androidx.compose.foundation.BorderStroke(if(selected)1.5.dp else 1.dp,if(selected)EwAmber else EwBorder)){
  Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
   Row(verticalAlignment=Alignment.CenterVertically){
    RadioButton(selected=selected,onClick=onClick,colors=RadioButtonDefaults.colors(selectedColor=EwAmber))
    Column(Modifier.weight(1f)){Text(title,color=EwText,style=MaterialTheme.typography.titleMedium);Text(subtitle,color=EwMuted,style=MaterialTheme.typography.bodySmall)}
    Text(size,color=EwAmber,fontFamily=FontFamily.Monospace,style=MaterialTheme.typography.titleMedium)
   }
   features.forEach{Text("✓  $it",color=EwOk,style=MaterialTheme.typography.bodySmall)}
   cons.forEach{Text("—  $it",color=EwMuted,style=MaterialTheme.typography.bodySmall)}
  }
 }
}

@Composable
private fun MainShell(
 experimentId:String,state:UiState,usedBytes:Long,limitBytes:Long,onTab:(MainTab)->Unit,onView:(ExperimentView)->Unit,
 onDraft:(String)->Unit,onSender:(String)->Unit,onSend:()->Unit,onMaxSend:()->Unit,
 onKey:(String)->Unit,onVisible:(Boolean)->Unit,onModel:(String)->Unit,onCheckApi:()->Unit,
 onDeleteKey:()->Unit,apiConnected:Boolean,onRefreshReadiness:()->Unit,
 onExtraAction:(String,String)->Unit,installedPackages:Set<String>,linuxInstalled:Boolean,
 readiness:String,onLaunchAgent:()->Unit,onRestartSetup:()->Unit
){
 Column(Modifier.fillMaxSize().background(EwBg).statusBarsPadding().navigationBarsPadding()){
  Row(Modifier.fillMaxWidth().padding(horizontal=20.dp,vertical=15.dp),verticalAlignment=Alignment.CenterVertically){
   Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)){
    Text("EMPTY WORLD",color=EwAmber,style=MaterialTheme.typography.titleLarge)
    Text(if(state.tab==MainTab.EXPERIMENT)"ВИРТУАЛЬНЫЙ КОМПЬЮТЕР · ОДИН ИИ" else "КОНФИГУРАЦИЯ СИСТЕМЫ",color=EwMuted,style=MaterialTheme.typography.labelSmall)
   }
   Surface(color=EwCard,shape=RoundedCornerShape(30.dp),border=androidx.compose.foundation.BorderStroke(1.dp,EwBorder)){
    Text("0.6",Modifier.padding(horizontal=13.dp,vertical=7.dp),color=EwAmber,fontFamily=FontFamily.Monospace)
   }
  }
  HorizontalDivider(color=EwBorder)
  Box(Modifier.weight(1f)){
   if(state.tab==MainTab.EXPERIMENT){
    Column(Modifier.fillMaxSize().padding(horizontal=16.dp,vertical=12.dp)){
     TelemetryPanel(experimentId)
     Spacer(Modifier.height(12.dp))
     ScrollableTabRow(selectedTabIndex=state.experimentView.ordinal,containerColor=EwBg,contentColor=EwAmber,edgePadding=0.dp,divider={HorizontalDivider(color=EwBorder)}){
      listOf("Компьютер","Переписка","MAX","История").forEachIndexed{i,label->Tab(selected=state.experimentView.ordinal==i,onClick={onView(ExperimentView.values()[i])},text={Text(label,maxLines=1)})}
     }
     Spacer(Modifier.height(10.dp))
     AnimatedContent(targetState=state.experimentView,label="ew-main-content"){view->
      when(view){
       ExperimentView.PC->PcObserver(experimentId)
       ExperimentView.CHAT->ChatPanel(state,onDraft,onSender,onSend,apiConnected)
       ExperimentView.MAX->MaxPanel(state,onDraft,onSender,onMaxSend)
       ExperimentView.JOURNAL->JournalPanel(experimentId)
      }
     }
    }
   }else SettingsPanel(experimentId,state,usedBytes,limitBytes,onKey,onVisible,onModel,onCheckApi,onDeleteKey,onRefreshReadiness,onExtraAction,installedPackages,linuxInstalled,readiness,onRestartSetup)
  }
  NavigationBar(containerColor=EwCard,contentColor=EwText,tonalElevation=0.dp){
   NavigationBarItem(selected=state.tab==MainTab.EXPERIMENT,onClick={onTab(MainTab.EXPERIMENT)},icon={Icon(Icons.Outlined.Science,null)},label={Text("Компьютер")},
    colors=NavigationBarItemDefaults.colors(selectedIconColor=EwAmber,selectedTextColor=EwAmber,indicatorColor=EwSelected,unselectedIconColor=EwMuted,unselectedTextColor=EwMuted))
   NavigationBarItem(selected=state.tab==MainTab.SETTINGS,onClick={onTab(MainTab.SETTINGS)},icon={Icon(Icons.Outlined.Settings,null)},label={Text("Настройки")},
    colors=NavigationBarItemDefaults.colors(selectedIconColor=EwAmber,selectedTextColor=EwAmber,indicatorColor=EwSelected,unselectedIconColor=EwMuted,unselectedTextColor=EwMuted))
  }
 }
}

@Composable
private fun TelemetryPanel(experimentId:String){
 val context=LocalContext.current
 val prefs=remember(experimentId){context.getSharedPreferences("empty_world_experiment_$experimentId",0)}
 val keyStore=remember(experimentId){ApiKeyStore(context,experimentId)}
 val meter=remember(experimentId){ResourceMeter(context,experimentId)}
 var snapshot by remember{mutableStateOf(meter.snapshot())}
 LaunchedEffect(experimentId){while(true){kotlinx.coroutines.delay(2500);snapshot=meter.snapshot()}}
 val sleeping=prefs.getLong("sleep_until",0L)>System.currentTimeMillis()
 val status=when{sleeping->"СОН";!keyStore.hasKey()->"НЕТ API";snapshot.chargePercent<20->"ЭКОНОМИЯ";prefs.getBoolean("auto_resume",false)->"РАБОТАЕТ";else->"ОЖИДАНИЕ"}
 CardBox{
  Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
   Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)){
    Text("СОСТОЯНИЕ СИСТЕМЫ",color=EwMuted,style=MaterialTheme.typography.labelSmall)
    Text(status,color=if(status=="РАБОТАЕТ")EwOk else EwAmber,style=MaterialTheme.typography.titleMedium)
    Text("Один автономный агент · V1",color=EwMuted,style=MaterialTheme.typography.bodySmall)
   }
   Column(horizontalAlignment=Alignment.End,verticalArrangement=Arrangement.spacedBy(3.dp)){
    Text("ВИРТУАЛЬНЫЙ ЗАРЯД",color=EwMuted,style=MaterialTheme.typography.labelSmall)
    Text("${snapshot.chargePercent}%",color=EwAmber,fontFamily=FontFamily.Monospace,style=MaterialTheme.typography.headlineMedium)
   }
  }
  LinearProgressIndicator(progress={snapshot.chargePercent/100f},modifier=Modifier.fillMaxWidth(),color=EwAmber,trackColor=EwBorder)
  Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
   Text("${snapshot.dailyInputTokens+snapshot.dailyOutputTokens} / ${snapshot.budgetTokens} токенов сегодня",color=EwMuted,style=MaterialTheme.typography.labelSmall)
   Text("${snapshot.stepsToday} шагов",color=EwMuted,style=MaterialTheme.typography.labelSmall)
  }
  Text("Локальный бюджет и виртуальная батарея — внутренняя модель мира, не квоты Google и не физическая телеметрия.",color=EwMuted,style=MaterialTheme.typography.labelSmall)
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
private fun ChatPanel(state:UiState,onDraft:(String)->Unit,onSender:(String)->Unit,onSend:()->Unit,apiConnected:Boolean){
 Column(Modifier.fillMaxSize().imePadding(),verticalArrangement=Arrangement.spacedBy(10.dp)){
  Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
   Column(Modifier.weight(1f)){Text("ЛИЧНАЯ ПЕРЕПИСКА",color=EwText,style=MaterialTheme.typography.titleMedium);Text("Диалог с моделью эксперимента",color=EwMuted,style=MaterialTheme.typography.labelSmall)}
   Surface(color=if(apiConnected)EwSelected else EwCard,shape=RoundedCornerShape(30.dp)){Text(if(apiConnected)"API ONLINE" else "LOCAL",Modifier.padding(horizontal=10.dp,vertical=6.dp),color=if(apiConnected)EwOk else EwMuted,style=MaterialTheme.typography.labelSmall)}
  }
  Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
   FilterChip(selected=state.sender=="Человек",onClick={onSender("Человек")},label={Text("Человек")})
   FilterChip(selected=state.sender=="ИИ",onClick={onSender("ИИ")},label={Text("ИИ")})
  }
  LazyColumn(Modifier.weight(1f).fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(8.dp),contentPadding=PaddingValues(vertical=6.dp)){
   if(state.messages.isEmpty())item{CardBox{Text("Переписка пока пуста",color=EwText);Text("Напиши сообщение, чтобы начать диалог.",color=EwMuted,style=MaterialTheme.typography.bodySmall)}}
   items(state.messages){line->CardBox{Text(line,color=EwText,style=MaterialTheme.typography.bodyMedium)}}
   if(state.chatBusy)item{Text("ИИ формирует ответ…",color=EwAmber,style=MaterialTheme.typography.labelSmall)}
  }
  Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
   OutlinedTextField(value=state.draft,onValueChange=onDraft,modifier=Modifier.weight(1f),placeholder={Text("Сообщение…")},singleLine=true,enabled=!state.chatBusy,shape=RoundedCornerShape(16.dp))
   Button(onClick=onSend,enabled=state.draft.isNotBlank()&&!state.chatBusy,shape=RoundedCornerShape(14.dp)){Text("Отправить")}
  }
  Text(if(apiConnected)"Сообщения человека передаются выбранной модели Gemini. История сохраняется локально." else "Без API сообщения сохраняются локально, но автоматический ответ модели недоступен.",color=EwMuted,style=MaterialTheme.typography.labelSmall)
 }
}

@Composable
private fun MaxPanel(state:UiState,onDraft:(String)->Unit,onSender:(String)->Unit,onSend:()->Unit){
 Column(Modifier.fillMaxSize().imePadding(),verticalArrangement=Arrangement.spacedBy(10.dp)){
  CardBox{
   Row(verticalAlignment=Alignment.CenterVertically){
    Column(Modifier.weight(1f)){Text("MAX",color=EwAmber,style=MaterialTheme.typography.headlineSmall);Text("МЕССЕНДЖЕР ВНУТРИ ВИРТУАЛЬНОГО ПК",color=EwMuted,style=MaterialTheme.typography.labelSmall)}
    Text("LOCAL",color=EwOk,fontFamily=FontFamily.Monospace,style=MaterialTheme.typography.labelSmall)
   }
   Text("Это вымышленное приложение компьютера ИИ. Входящие сообщения видит та же единственная модель, которая управляет компьютером.",color=EwMuted,style=MaterialTheme.typography.bodySmall)
  }
  Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
   FilterChip(selected=state.sender=="Человек",onClick={onSender("Человек")},label={Text("От человека")})
   FilterChip(selected=state.sender=="ИИ",onClick={onSender("ИИ")},label={Text("От ИИ")})
  }
  LazyColumn(Modifier.weight(1f).fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(7.dp),contentPadding=PaddingValues(vertical=4.dp)){
   if(state.maxMessages.isEmpty())item{CardBox{Text("Нет сообщений",color=EwText);Text("Отправь первое сообщение в локальный MAX.",color=EwMuted,style=MaterialTheme.typography.bodySmall)}}
   items(state.maxMessages){line->CardBox{Text(line,color=EwText)}}
  }
  Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
   OutlinedTextField(value=state.draft,onValueChange=onDraft,modifier=Modifier.weight(1f),placeholder={Text("Сообщение в MAX")},singleLine=true,shape=RoundedCornerShape(16.dp))
   Button(onClick=onSend,enabled=state.draft.isNotBlank(),shape=RoundedCornerShape(14.dp)){Text("Отправить")}
  }
  Text("Сообщения локальные и не отправляются в реальные сервисы.",color=EwMuted,style=MaterialTheme.typography.labelSmall)
 }
}

@Composable
private fun JournalPanel(experimentId:String){
 val context=LocalContext.current
 val prefs=remember(experimentId){context.getSharedPreferences("empty_world_experiment_$experimentId",0)}
 var log by remember{mutableStateOf(prefs.getString("log","")?:"")}
 LaunchedEffect(experimentId){while(true){kotlinx.coroutines.delay(1500);log=prefs.getString("log","")?:""}}
 Column(Modifier.fillMaxSize(),verticalArrangement=Arrangement.spacedBy(10.dp)){
  Text("ЖУРНАЛ МИРА",color=EwText,style=MaterialTheme.typography.titleMedium)
  Text("Наблюдения, переходы, решения агента и локальные заметки.",color=EwMuted,style=MaterialTheme.typography.bodySmall)
  CardBox(Modifier.weight(1f).fillMaxWidth()){
   Text(log.ifBlank{"История пока пуста. Записи появятся после запуска исследовательского цикла."},fontFamily=FontFamily.Monospace,style=MaterialTheme.typography.bodySmall,color=EwText)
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

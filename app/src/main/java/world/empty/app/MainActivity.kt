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
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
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

private val EwBg = Color(0xFF0B0B0A)
private val EwCard = Color(0xE81A1916)
private val EwSelected = Color(0xD829241A)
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
        window.statusBarColor = android.graphics.Color.rgb(11, 11, 10)
        window.navigationBarColor = android.graphics.Color.rgb(11, 11, 10)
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
                MatteBackdrop {
                Surface(
                    Modifier.fillMaxSize(),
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
                                val itemPrefs = context.getSharedPreferences("empty_world_experiment_${item.id}", 0)
                                val needsSetupRefresh = itemPrefs.getInt("setup_flow_version", 0) < 1
                                if (needsSetupRefresh) {
                                    itemPrefs.edit().putInt("setup_flow_version", 1).putBoolean("setup_complete", false).apply()
                                }
                                val installed = LinuxEnvironment(context, item.id).isInstalled()
                                val nextStep = if (installed && itemPrefs.getBoolean("setup_complete", false)) 3 else 0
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
                                        context.getSharedPreferences("empty_world_experiment_${record.id}", 0).edit().putInt("setup_flow_version", 1).apply()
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
                                                val measured = Regex("(\\d+)%").find(msg)?.groupValues?.get(1)?.toIntOrNull()
                                                store.change { old -> old.copy(
                                                    installProgress = msg,
                                                    installPercent = measured ?: if (msg.contains("распаков", true) || msg.contains("провер", true)) 0 else old.installPercent
                                                ) }
                                            }
                                            val pkgs = basePackages(state.profile)
                                            store.change { it.copy(installPercent = 0, installProgress = "APT: установка базовых пакетов…") }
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
                            onTab = { tab -> store.change { it.copy(tab = tab) } },
                            onExit = { activeExperimentId = ""; experiments = registry.all(); homeSettings = false },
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
                            onRestartSetup = { prefs.edit().putBoolean("setup_complete", false).putInt("setup_flow_version", 1).apply(); store.change { it.copy(setupStep = 0, installProgress = "Ожидание", installPercent = 0) } }
                        )
                    }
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
 val animatedInstallProgress by animateFloatAsState(targetValue=if(installed)1f else (state.installPercent.coerceIn(0,100)/100f),animationSpec=tween(420),label="linux-install-progress")
 Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()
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
  AnimatedContent(targetState=state.setupStep,transitionSpec={ (fadeIn(tween(280))+slideInHorizontally(tween(280)){it/12}) togetherWith (fadeOut(tween(180))+slideOutHorizontally(tween(180)){-it/18}) },label="setup-step"){step->
  when(step){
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
     else if(state.installBusy&&state.installPercent>0){Text("${state.installPercent}%",color=EwText,style=MaterialTheme.typography.headlineLarge,fontFamily=FontFamily.Monospace);LinearProgressIndicator(progress={animatedInstallProgress},modifier=Modifier.fillMaxWidth(),color=EwAmber,trackColor=EwBorder)}
     else if(state.installBusy)LinearProgressIndicator(modifier=Modifier.fillMaxWidth(),color=EwAmber,trackColor=EwBorder)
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
}

@Composable
private fun ProfileChoice(title:String,size:String,subtitle:String,selected:Boolean,onClick:()->Unit,features:List<String>,cons:List<String>){
 MatteCard(modifier=Modifier.clickable(onClick=onClick),selected=selected){
  Row(verticalAlignment=Alignment.CenterVertically){
   RadioButton(selected=selected,onClick=onClick,colors=RadioButtonDefaults.colors(selectedColor=EwAmber))
   Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)){
    Text(title,color=EwText,style=MaterialTheme.typography.titleMedium)
    Text(subtitle,color=EwMuted,style=MaterialTheme.typography.bodySmall)
   }
   MattePill(size,highlighted=selected)
  }
  androidx.compose.animation.AnimatedVisibility(visible=selected,enter=fadeIn(tween(220))+androidx.compose.animation.expandVertically(tween(220)),exit=fadeOut(tween(140))+androidx.compose.animation.shrinkVertically(tween(140))){
   Column(verticalArrangement=Arrangement.spacedBy(5.dp)){
    features.forEach{Text("✓  "+it,color=EwOk,style=MaterialTheme.typography.bodySmall)}
    cons.forEach{Text("—  "+it,color=EwMuted,style=MaterialTheme.typography.bodySmall)}
   }
  }
 }
}

@Composable
private fun MainShell(
 experimentId:String,state:UiState,usedBytes:Long,limitBytes:Long,onTab:(MainTab)->Unit,onExit:()->Unit,onView:(ExperimentView)->Unit,
 onDraft:(String)->Unit,onSender:(String)->Unit,onSend:()->Unit,onMaxSend:()->Unit,
 onKey:(String)->Unit,onVisible:(Boolean)->Unit,onModel:(String)->Unit,onCheckApi:()->Unit,
 onDeleteKey:()->Unit,apiConnected:Boolean,onRefreshReadiness:()->Unit,
 onExtraAction:(String,String)->Unit,installedPackages:Set<String>,linuxInstalled:Boolean,
 readiness:String,onLaunchAgent:()->Unit,onRestartSetup:()->Unit
){
 Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()){
  Row(Modifier.fillMaxWidth().padding(horizontal=14.dp,vertical=12.dp),verticalAlignment=Alignment.CenterVertically){
   TextButton(onClick=onExit){Text("← Миры",color=EwMuted)}
   Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)){
    Text("EMPTY WORLD",color=EwAmber,style=MaterialTheme.typography.titleMedium)
    Text(if(state.tab==MainTab.EXPERIMENT)"ВИРТУАЛЬНЫЙ КОМПЬЮТЕР · V1" else "КОНФИГУРАЦИЯ СИСТЕМЫ",color=EwMuted,style=MaterialTheme.typography.labelSmall)
   }
   if(state.tab==MainTab.EXPERIMENT)TextButton(onClick=onLaunchAgent){Text("Цикл ИИ",color=EwAmber)}
   MattePill("0.6",highlighted=true)
  }
  HorizontalDivider(color=EwBorder)
  Box(Modifier.weight(1f)){
   if(state.tab==MainTab.EXPERIMENT){
    Column(Modifier.fillMaxSize().padding(horizontal=16.dp,vertical=12.dp)){
     TelemetryPanel(experimentId)
     Spacer(Modifier.height(12.dp))
     ScrollableTabRow(selectedTabIndex=state.experimentView.ordinal,containerColor=Color.Transparent,contentColor=EwAmber,edgePadding=0.dp,divider={HorizontalDivider(color=EwBorder)}){
      listOf("Компьютер","Переписка","MAX","История").forEachIndexed{i,label->Tab(selected=state.experimentView.ordinal==i,onClick={onView(ExperimentView.values()[i])},text={Text(label,maxLines=1)})}
     }
     Spacer(Modifier.height(10.dp))
     AnimatedContent(
     targetState=state.experimentView,
     transitionSpec={ (fadeIn(tween(260))+slideInHorizontally(tween(260)){it/14}) togetherWith (fadeOut(tween(180))+slideOutHorizontally(tween(180)){-it/20}) },
     label="ew-main-content"
    ){view->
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
 val animatedCharge by animateFloatAsState(targetValue=snapshot.chargePercent.coerceIn(0,100)/100f,animationSpec=tween(650),label="virtual-charge")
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
  LinearProgressIndicator(progress={animatedCharge},modifier=Modifier.fillMaxWidth(),color=EwAmber,trackColor=EwBorder)
  Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
   Text("${snapshot.dailyInputTokens+snapshot.dailyOutputTokens} / ${snapshot.budgetTokens} токенов сегодня",color=EwMuted,style=MaterialTheme.typography.labelSmall)
   Text("${snapshot.stepsToday} шагов",color=EwMuted,style=MaterialTheme.typography.labelSmall)
  }
  Text("Локальный бюджет и виртуальная батарея — внутренняя модель мира, не квоты Google и не физическая телеметрия.",color=EwMuted,style=MaterialTheme.typography.labelSmall)
 }
}

@Composable
private fun PcObserver(experimentId:String){
 val context=LocalContext.current
 val prefs=remember(experimentId){context.getSharedPreferences("empty_world_experiment_$experimentId",0)}
 var url by remember{mutableStateOf(prefs.getString("current_url","https://www.reddit.com/")?:"https://www.reddit.com/")}
 var pageTitle by remember{mutableStateOf("Публичная страница")}
 var note by remember{mutableStateOf(prefs.getString("note:$url","")?:"")}
 var currentApp by remember{mutableStateOf(prefs.getString("current_app","browser")?:"browser")}
 var maxMessages by remember{mutableStateOf(emptyList<String>())}
 LaunchedEffect(experimentId){
  while(true){
   currentApp=prefs.getString("current_app","browser")?:"browser"
   maxMessages=try{val arr=org.json.JSONArray(prefs.getString("max_messages","[]"));(0 until arr.length()).map{arr.optString(it)}}catch(_:Exception){emptyList()}
   kotlinx.coroutines.delay(1500)
  }
 }
 val commands=prefs.getString("log","").orEmpty().lineSequence().filter{it.contains("КОМАНДА")||it.contains("/status")||it.contains("/save")||it.contains("/sleep")||it.contains("/help")}.toList().takeLast(4)
 LaunchedEffect(url){note=prefs.getString("note:$url","")?:""}
 val chrome=rememberLocationAwareWebChromeClient()
 val webView=remember{
  WebView(context).apply{
   settings.javaScriptEnabled=true;settings.domStorageEnabled=true;settings.allowFileAccess=false;settings.allowContentAccess=false;settings.setGeolocationEnabled(true)
   webChromeClient=chrome
   webViewClient=object:WebViewClient(){
    override fun onPageFinished(view:WebView,address:String){url=address;pageTitle=view.title?:address;prefs.edit().putString("current_url",address).putString("current_app","browser").apply()}
   }
   loadUrl(url)
  }
 }
 DisposableEffect(webView){onDispose{webView.stopLoading();webView.destroy()}}
 Column(Modifier.fillMaxSize(),verticalArrangement=Arrangement.spacedBy(10.dp)){
  Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
   Column(Modifier.weight(1f)){Text("ВИРТУАЛЬНЫЙ КОМПЬЮТЕР",color=EwText,style=MaterialTheme.typography.titleMedium);Text("ЭКРАН НАБЛЮДЕНИЯ · ТОЛЬКО ПРОСМОТР",color=EwMuted,style=MaterialTheme.typography.labelSmall)}
   Surface(color=EwSelected,shape=RoundedCornerShape(30.dp)){Text(if(currentApp=="MAX")"MAX" else "BROWSER",Modifier.padding(horizontal=10.dp,vertical=6.dp),color=EwAmber,style=MaterialTheme.typography.labelSmall)}
  }
  CardBox(Modifier.weight(1f).fillMaxWidth()){
   Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){
    Text("МОНИТОР",color=EwMuted,style=MaterialTheme.typography.labelSmall)
    Text("●  ONLINE",color=EwOk,style=MaterialTheme.typography.labelSmall)
   }
   if(currentApp=="MAX"){
    Text("MAX · МЕССЕНДЖЕР",color=EwAmber,style=MaterialTheme.typography.titleMedium)
    LazyColumn(Modifier.weight(1f).fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(6.dp)){
     if(maxMessages.isEmpty())item{Text("Входящих сообщений пока нет.",color=EwMuted,style=MaterialTheme.typography.bodySmall)}
     items(maxMessages){line->Surface(Modifier.fillMaxWidth(),color=EwSelected,shape=RoundedCornerShape(12.dp)){Text(line,Modifier.padding(11.dp),color=EwText,style=MaterialTheme.typography.bodySmall)}}
    }
    Text("Входящие сообщения доступны той же модели, которая управляет компьютером.",color=EwMuted,style=MaterialTheme.typography.labelSmall)
   }else{
    Text(pageTitle,color=EwText,style=MaterialTheme.typography.titleSmall,maxLines=1)
    Surface(Modifier.fillMaxWidth().weight(1f),color=Color(0xFF0D0D0D),shape=RoundedCornerShape(14.dp),border=androidx.compose.foundation.BorderStroke(1.dp,EwBorder)){
     AndroidView(factory={webView},modifier=Modifier.fillMaxSize().padding(3.dp))
    }
    Text(url,color=EwMuted,fontFamily=FontFamily.Monospace,style=MaterialTheme.typography.labelSmall,maxLines=2)
   }
  }
  if(commands.isNotEmpty())CardBox{
   Text("ПОСЛЕДНИЕ КОМАНДЫ",color=EwMuted,style=MaterialTheme.typography.labelSmall)
   commands.forEach{Text(it,color=EwText,fontFamily=FontFamily.Monospace,style=MaterialTheme.typography.labelSmall)}
  }
  if(note.isNotBlank())CardBox{
   Text("ЛОКАЛЬНАЯ ПРИВАТНАЯ ЗАМЕТКА",color=EwWarn,style=MaterialTheme.typography.labelSmall)
   Text(note,color=EwText,style=MaterialTheme.typography.bodySmall)
   Text("Заметка хранится на устройстве и не публикуется на сайте.",color=EwMuted,style=MaterialTheme.typography.labelSmall)
  }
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
 experimentId:String,state:UiState,usedBytes:Long,limitBytes:Long,onKey:(String)->Unit,onVisible:(Boolean)->Unit,
 onModel:(String)->Unit,onCheckApi:()->Unit,onDeleteKey:()->Unit,onRefresh:()->Unit,
 onExtraAction:(String,String)->Unit,installed:Set<String>,linuxInstalled:Boolean,readiness:String,onRestartSetup:()->Unit
){
 val context=LocalContext.current
 val keyStore=remember(experimentId){ApiKeyStore(context,experimentId)}
 val modelPrefs=remember(experimentId){context.getSharedPreferences("empty_world_model_info_$experimentId",0)}
 val savedInputLimit=modelPrefs.getLong("input_limit",0L)
 val savedOutputLimit=modelPrefs.getLong("output_limit",0L)
 val savedModelName=modelPrefs.getString("display_name",state.selectedModel)?:state.selectedModel
 val scope=rememberCoroutineScope()
 var modelOptions by remember(experimentId){mutableStateOf(emptyList<GeminiModelInfo>())}
 var modelMenu by remember{mutableStateOf(false)}
 var lookupBusy by remember{mutableStateOf(false)}
 var lookupMessage by remember{mutableStateOf("")}
 var section by remember(experimentId){mutableIntStateOf(0)}
 val labels=listOf("ИИ и API","Linux","Хранилище","Система")
 Column(Modifier.fillMaxSize().imePadding().padding(horizontal=16.dp,vertical=14.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
  Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
   Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)){
    Text("Центр управления",color=EwText,style=MaterialTheme.typography.headlineMedium)
    Text("НАСТРОЙКИ ЭТОГО МИРА · "+experimentId,color=EwMuted,style=MaterialTheme.typography.labelSmall,maxLines=1)
   }
   MattePill(if(keyStore.hasKey())"API ACTIVE" else "API OFFLINE",highlighted=keyStore.hasKey())
  }
  ScrollableTabRow(selectedTabIndex=section,containerColor=Color.Transparent,contentColor=EwAmber,edgePadding=0.dp,divider={HorizontalDivider(color=EwBorder)}){
   labels.forEachIndexed{i,label->Tab(selected=section==i,onClick={section=i},text={Text(label,maxLines=1)})}
  }
  AnimatedContent(
   targetState=section,
   modifier=Modifier.weight(1f),
   transitionSpec={ (fadeIn(tween(220))+slideInHorizontally(tween(220)){it/16}) togetherWith (fadeOut(tween(160))+slideOutHorizontally(tween(160)){-it/24}) },
   label="settings-sections"
  ){page->
   Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)){
    when(page){
     0->{
      MatteCard{
       Row(verticalAlignment=Alignment.CenterVertically){
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)){
         Text("Подключение модели",color=EwText,style=MaterialTheme.typography.titleLarge)
         Text("GOOGLE AI STUDIO · GEMINI API",color=EwAmber,style=MaterialTheme.typography.labelSmall)
        }
        MattePill(if(keyStore.hasKey())"КЛЮЧ СОХРАНЁН" else "НУЖЕН КЛЮЧ",highlighted=keyStore.hasKey())
       }
       Text("Ключ проверяется реальным запросом к Google. Список моделей загружается из API, а не из зашитого каталога.",color=EwMuted,style=MaterialTheme.typography.bodySmall)
       OutlinedTextField(value=state.apiKey,onValueChange=onKey,modifier=Modifier.fillMaxWidth(),label={Text("API key")},singleLine=true,
        visualTransformation=if(state.apiVisible)VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Password),
        trailingIcon={TextButton(onClick={onVisible(!state.apiVisible)}){Text(if(state.apiVisible)"Скрыть" else "Показать")}},shape=RoundedCornerShape(15.dp))
       Row(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically){
        OutlinedButton(onClick={
         scope.launch{
          lookupBusy=true;lookupMessage="Запрашиваем список моделей у Google…"
          try{
           val key=state.apiKey.trim().ifBlank{keyStore.read().orEmpty()}
           modelOptions=GeminiApi.listModels(key)
           lookupMessage=if(modelOptions.isEmpty())"API не вернуло моделей с generateContent." else "Получено моделей: "+modelOptions.size+". Данные пришли от API."
           if(modelOptions.isNotEmpty()&&state.selectedModel !in modelOptions.map{it.id})onModel(modelOptions.first().id)
          }catch(e:Exception){lookupMessage="Ошибка каталога: "+(e.message?: "сетевая ошибка")}
          finally{lookupBusy=false}
         }
        },enabled=!lookupBusy&&(state.apiKey.isNotBlank()||keyStore.hasKey()),modifier=Modifier.weight(1f)){Text(if(lookupBusy)"Загрузка…" else "Получить модели")}
        Box{
         TextButton(onClick={modelMenu=true},enabled=modelOptions.isNotEmpty()){Text("Выбрать")}
         DropdownMenu(expanded=modelMenu,onDismissRequest={modelMenu=false}){
          modelOptions.forEach{option->DropdownMenuItem(text={Column{Text(option.displayName);Text(option.id,color=EwMuted,style=MaterialTheme.typography.labelSmall)}},onClick={onModel(option.id);modelMenu=false})}
         }
        }
       }
       OutlinedTextField(value=state.selectedModel,onValueChange=onModel,modifier=Modifier.fillMaxWidth(),singleLine=true,label={Text("ID выбранной модели")},shape=RoundedCornerShape(15.dp))
       Button(onClick=onCheckApi,enabled=(state.apiKey.isNotBlank()||keyStore.hasKey())&&!state.apiBusy,modifier=Modifier.fillMaxWidth().height(52.dp)){
        Text(if(state.apiBusy)"Проверяем соединение…" else "Проверить API и сохранить ключ")
       }
       if(keyStore.hasKey())OutlinedButton(onClick=onDeleteKey,modifier=Modifier.fillMaxWidth()){Text("Удалить защищённый ключ")}
       if(lookupMessage.isNotBlank())Text(lookupMessage,color=EwMuted,style=MaterialTheme.typography.bodySmall)
       if(state.apiMessage.isNotBlank())Text(state.apiMessage,color=if(state.apiMessage.contains("ошибка",true)||state.apiMessage.contains("не пройдена",true))EwError else EwOk,style=MaterialTheme.typography.bodySmall)
       Text("Лимиты RPM/TPM/RPD не публикуются этим API для чтения приложением. Здесь показывается только контекст модели, возвращённый API; лимиты тарифа не выдумываются.",color=EwMuted,style=MaterialTheme.typography.labelSmall)
      }
      MatteCard{
       Text("Параметры модели",color=EwText,style=MaterialTheme.typography.titleLarge)
       Text("Активная модель: "+state.selectedModel,color=EwAmber,fontFamily=FontFamily.Monospace,style=MaterialTheme.typography.bodySmall)
       Text(if(savedInputLimit>0L||savedOutputLimit>0L) "Модель: "+savedModelName+" · вход: "+savedInputLimit+" · выход: "+savedOutputLimit+" токенов." else "Лимиты контекста появятся после успешной проверки модели.",color=EwMuted,style=MaterialTheme.typography.bodySmall)
      }
     }
     1->{
      MatteCard{
       Row(verticalAlignment=Alignment.CenterVertically){
        Column(Modifier.weight(1f)){Text("Debian ARM64",color=EwText,style=MaterialTheme.typography.titleLarge);Text("PRoot · APT · СИСТЕМНАЯ СРЕДА",color=EwMuted,style=MaterialTheme.typography.labelSmall)}
        MattePill(if(linuxInstalled)"УСТАНОВЛЕНА" else "НЕ УСТАНОВЛЕНА",highlighted=linuxInstalled)
       }
       Text("Состояние: "+(if(linuxInstalled)"среда доступна" else "сначала пройди обязательную установку"),color=EwMuted,style=MaterialTheme.typography.bodySmall)
       extraCatalog.forEach{item->
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
         Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)){
          Text(item.title,color=EwText,style=MaterialTheme.typography.bodyMedium)
          Text(item.description,color=EwMuted,style=MaterialTheme.typography.labelSmall)
          Text(if(item.id in installed)"УСТАНОВЛЕНО" else "НЕ УСТАНОВЛЕНО",color=if(item.id in installed)EwOk else EwMuted,style=MaterialTheme.typography.labelSmall)
         }
         if(item.id in installed)TextButton(onClick={onExtraAction("remove",item.id)},enabled=!state.extraBusy){Text("Удалить")}
         else TextButton(onClick={onExtraAction("install",item.id)},enabled=linuxInstalled&&!state.extraBusy){Text("Добавить")}
        }
        HorizontalDivider(color=EwBorder)
       }
       OutlinedButton(onClick={onExtraAction("update","")},enabled=linuxInstalled&&!state.extraBusy,modifier=Modifier.fillMaxWidth()){Text(if(state.extraBusy)"APT выполняется…" else "Обновить индексы APT")}
       if(state.extraMessage.isNotBlank())Text(state.extraMessage,color=EwMuted,fontFamily=FontFamily.Monospace,style=MaterialTheme.typography.labelSmall)
      }
      MatteCard{
       Text("Диагностика Linux",color=EwText,style=MaterialTheme.typography.titleMedium)
       Text(readiness,color=EwMuted,fontFamily=FontFamily.Monospace,style=MaterialTheme.typography.bodySmall)
       OutlinedButton(onClick=onRefresh,modifier=Modifier.fillMaxWidth()){Text("Обновить диагностику")}
      }
     }
     2->{
      MatteCard{
       Text("Диск этого мира",color=EwText,style=MaterialTheme.typography.titleLarge)
       Text(formatGiB(usedBytes)+" / "+formatGiB(limitBytes)+" ГБ",color=EwAmber,fontFamily=FontFamily.Monospace,style=MaterialTheme.typography.headlineMedium)
       val ratio=(usedBytes.toFloat()/limitBytes.coerceAtLeast(1L)).coerceIn(0f,1f)
       LinearProgressIndicator(progress={ratio},modifier=Modifier.fillMaxWidth(),color=EwAmber,trackColor=EwBorder)
       Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
        Text("Занято",color=EwMuted,style=MaterialTheme.typography.labelSmall)
        Text(((ratio*100).toInt()).toString()+"%",color=EwAmber,style=MaterialTheme.typography.labelSmall)
       }
       Text("Квота внутри каталога приложения. Это не дополнительная физическая память телефона.",color=EwMuted,style=MaterialTheme.typography.bodySmall)
       Text("Свободно в разделе приложения: "+formatGiB(context.filesDir.usableSpace)+" ГБ",color=EwMuted,style=MaterialTheme.typography.labelSmall)
      }
     }
     else->{
      MatteCard{
       Text("Состояние системы",color=EwText,style=MaterialTheme.typography.titleLarge)
       Text(readiness,color=EwMuted,fontFamily=FontFamily.Monospace,style=MaterialTheme.typography.bodySmall)
       OutlinedButton(onClick=onRefresh,modifier=Modifier.fillMaxWidth()){Text("Проверить компоненты")}
      }
      MatteCard{
       Text("Первичная настройка",color=EwText,style=MaterialTheme.typography.titleLarge)
       Text("Запустить мастер установки заново. Уже установленный Debian будет сохранён.",color=EwMuted,style=MaterialTheme.typography.bodySmall)
       OutlinedButton(onClick=onRestartSetup,modifier=Modifier.fillMaxWidth().height(50.dp)){Text("Открыть мастер настройки")}
      }
      MatteCard{
       Text("Безопасность",color=EwText,style=MaterialTheme.typography.titleLarge)
       Text("API-ключ хранится отдельно для каждого мира с использованием Android Keystore. История, заметки и Linux-среда также изолированы.",color=EwMuted,style=MaterialTheme.typography.bodySmall)
      }
     }
    }
   }
  }
 }
}

@Composable
private fun CardBox(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    MatteCard(modifier = modifier.padding(vertical = 5.dp), content = content)
}

private fun formatGiB(bytes: Long): String = String.format(java.util.Locale.US, "%.2f", bytes.toDouble() / (1024.0 * 1024.0 * 1024.0)).replace(".", ",")

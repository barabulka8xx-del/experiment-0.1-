package world.empty.app

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class ExperimentRecord(val id: String, val name: String, val modelId: String, val createdAt: Long)

class ExperimentRegistry(context: Context) {
    private val prefs = context.getSharedPreferences("empty_world_registry", Context.MODE_PRIVATE)
    fun all(): List<ExperimentRecord> {
        val array = try { JSONArray(prefs.getString("items", "[]")) } catch (_: Exception) { JSONArray() }
        return (0 until array.length()).mapNotNull { i ->
            val item = array.optJSONObject(i) ?: return@mapNotNull null
            val id = item.optString("id")
            if (id.isBlank()) null else ExperimentRecord(id, item.optString("name", "Эксперимент"),
                item.optString("model", ""), item.optLong("created"))
        }
    }
    fun add(name: String, modelId: String): ExperimentRecord {
        val record = ExperimentRecord(UUID.randomUUID().toString(), name.trim().ifBlank { "Новый эксперимент" }, modelId, System.currentTimeMillis())
        val items = all() + record
        val array = JSONArray()
        items.forEach { array.put(JSONObject().put("id", it.id).put("name", it.name).put("model", it.modelId).put("created", it.createdAt)) }
        prefs.edit().putString("items", array.toString()).apply()
        return record
    }
    fun remove(id: String) {
        val array = JSONArray()
        all().filterNot { it.id == id }.forEach { array.put(JSONObject().put("id", it.id).put("name", it.name).put("model", it.modelId).put("created", it.createdAt)) }
        prefs.edit().putString("items", array.toString()).apply()
    }
}

@Composable
fun ExperimentHome(
    experiments: List<ExperimentRecord>,
    activeTab: Boolean,
    busy: Boolean,
    message: String,
    onCreate: (String, String, String) -> Unit,
    onSelect: (ExperimentRecord) -> Unit,
    onSettings: () -> Unit,
    onExperiments: () -> Unit
) {
    var showCreate by remember { mutableStateOf(false) }
    val palette = EmptyWorldPalette
    Column(
        Modifier.fillMaxSize().background(palette.background)
            .statusBarsPadding().navigationBarsPadding()
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text("EMPTY WORLD", color = palette.cyan, style = MaterialTheme.typography.titleMedium)
                Text("ЛАБОРАТОРИЯ ОДНОГО ИИ", color = palette.muted, style = MaterialTheme.typography.labelSmall)
            }
            Surface(color = palette.elevated, shape = RoundedCornerShape(50), border = BorderStroke(1.dp, palette.border)) {
                Text("V0.69", Modifier.padding(horizontal = 12.dp, vertical = 7.dp), color = palette.cyan, style = MaterialTheme.typography.labelSmall)
            }
        }
        HorizontalDivider(color = palette.border)
        Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 20.dp, vertical = 22.dp)) {
            Text(if (activeTab) "Эксперименты" else "Меню EMPTY WORLD", style = MaterialTheme.typography.headlineMedium, color = palette.text)
            Text(
                if (activeTab) "Каждый эксперимент — отдельный компьютер, память и API-доступ одного ИИ."
                else "Быстрый доступ к настройкам выбранной среды, Linux, API и диагностике.",
                color = palette.muted, style = MaterialTheme.typography.bodyMedium
            )
            Spacer(Modifier.height(22.dp))
            if (activeTab) {
                Button(
                    onClick = { showCreate = true },
                    modifier = Modifier.fillMaxWidth().height(54.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = palette.cyan, contentColor = Color(0xFF061316))
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = null)
                    Spacer(Modifier.width(9.dp))
                    Text("Создать эксперимент", style = MaterialTheme.typography.titleSmall)
                }
                Spacer(Modifier.height(22.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("ВАШИ ЭКСПЕРИМЕНТЫ", color = palette.muted, style = MaterialTheme.typography.labelSmall)
                    Spacer(Modifier.weight(1f))
                    Text(experiments.size.toString().padStart(2, '0'), color = palette.cyan, style = MaterialTheme.typography.labelMedium)
                }
                Spacer(Modifier.height(10.dp))
                if (experiments.isEmpty()) {
                    Surface(
                        Modifier.fillMaxWidth(),
                        color = palette.surface,
                        shape = RoundedCornerShape(18.dp),
                        border = BorderStroke(1.dp, palette.border)
                    ) {
                        Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(Icons.Outlined.Science, null, tint = palette.cyan, modifier = Modifier.size(30.dp))
                            Text("Пока нет экспериментов", color = palette.text, style = MaterialTheme.typography.titleMedium)
                            Text("Создай первый: укажи API-ключ и выбери модель из тех, которые реально доступны твоему проекту Google AI Studio.", color = palette.muted)
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(11.dp),
                        contentPadding = PaddingValues(bottom = 16.dp)
                    ) {
                        items(experiments, key = { it.id }) { item ->
                            Surface(
                                Modifier.fillMaxWidth().clickable { onSelect(item) },
                                color = palette.surface,
                                shape = RoundedCornerShape(17.dp),
                                border = BorderStroke(1.dp, palette.border),
                                shadowElevation = 2.dp
                            ) {
                                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Surface(color = palette.elevated, shape = RoundedCornerShape(12.dp)) {
                                        Icon(Icons.Outlined.Science, null, tint = palette.cyan, modifier = Modifier.padding(12.dp).size(23.dp))
                                    }
                                    Spacer(Modifier.width(13.dp))
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(item.name, color = palette.text, style = MaterialTheme.typography.titleMedium)
                                        Text(item.modelId, color = palette.muted, style = MaterialTheme.typography.bodySmall)
                                        Text("ОТКРЫТЬ СРЕДУ  →", color = palette.cyan, style = MaterialTheme.typography.labelSmall)
                                    }
                                    Text("›", color = palette.muted, style = MaterialTheme.typography.headlineMedium)
                                }
                            }
                        }
                    }
                }
            } else {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    HomeInfoCard("AI / API", "Ключ Gemini, динамический список моделей и проверка соединения находятся в меню выбранного эксперимента.")
                    HomeInfoCard("Linux и инструменты", "Базовый комплект, дополнительные APT-пакеты и расчёт установки находятся в разделе Linux.")
                    HomeInfoCard("Хранилище и система", "Квота 35 ГБ, свободное место телефона и диагностика доступны в отдельных разделах меню среды.")
                    HomeInfoCard("Один ИИ · V1", "Компьютер, чат и MAX используют одну модель. Мультиагентность не входит в V1.")
                    Text("ВЫБЕРИ ЭКСПЕРИМЕНТ, ЧТОБЫ ОТКРЫТЬ ЕГО МЕНЮ", color = palette.cyan, style = MaterialTheme.typography.labelSmall)
                    if (experiments.isEmpty()) {
                        Text("Сначала создай эксперимент во вкладке «Эксперименты».", color = palette.muted, style = MaterialTheme.typography.bodySmall)
                    } else {
                        experiments.forEach { item ->
                            Surface(
                                Modifier.fillMaxWidth().clickable { onSelect(item) },
                                color = palette.elevated,
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, palette.border)
                            ) {
                                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(item.name, color = palette.text, style = MaterialTheme.typography.titleSmall)
                                        Text(item.modelId, color = palette.muted, style = MaterialTheme.typography.labelSmall)
                                    }
                                    Text("ОТКРЫТЬ МЕНЮ →", color = palette.cyan, style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }
            }
            if (message.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                Surface(color = palette.elevated, shape = RoundedCornerShape(12.dp), border = BorderStroke(1.dp, palette.border)) {
                    Text(message, Modifier.padding(13.dp), color = palette.warning, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        NavigationBar(containerColor = palette.surface, contentColor = palette.text, tonalElevation = 8.dp) {
            NavigationBarItem(
                selected = activeTab, onClick = onExperiments,
                icon = { Icon(Icons.Outlined.Science, contentDescription = null) },
                label = { Text("Эксперименты") },
                colors = NavigationBarItemDefaults.colors(selectedIconColor = palette.cyan, selectedTextColor = palette.cyan,
                    indicatorColor = palette.elevated, unselectedIconColor = palette.muted, unselectedTextColor = palette.muted)
            )
            NavigationBarItem(
                selected = !activeTab, onClick = onSettings,
                icon = { Icon(Icons.Outlined.Settings, contentDescription = null) },
                label = { Text("Меню") },
                colors = NavigationBarItemDefaults.colors(selectedIconColor = palette.cyan, selectedTextColor = palette.cyan,
                    indicatorColor = palette.elevated, unselectedIconColor = palette.muted, unselectedTextColor = palette.muted)
            )
        }
    }
    if (showCreate) {
        CreateExperimentDialog(
            busy = busy,
            serverMessage = message,
            onDismiss = { if (!busy) showCreate = false },
            onCreate = onCreate
        )
    }
}

@Composable
private fun HomeInfoCard(title: String, body: String) {
    Surface(
        Modifier.fillMaxWidth(),
        color = EmptyWorldPalette.surface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, EmptyWorldPalette.border)
    ) {
        Column(Modifier.padding(17.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, color = EmptyWorldPalette.gold, style = MaterialTheme.typography.titleSmall)
            Text(body, color = EmptyWorldPalette.muted, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun CreateExperimentDialog(
    busy: Boolean,
    serverMessage: String,
    onDismiss: () -> Unit,
    onCreate: (String, String, String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var token by remember { mutableStateOf("") }
    var model by remember { mutableStateOf("") }
    var showToken by remember { mutableStateOf(false) }
    var discovering by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf(false) }
    var models by remember { mutableStateOf(emptyList<GeminiModelInfo>()) }
    var discoveryMessage by remember { mutableStateOf("Сначала получи список моделей по своему API-ключу.") }
    val scope = rememberCoroutineScope()
    val palette = EmptyWorldPalette

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp).widthIn(max = 520.dp)
                .heightIn(max = 760.dp).imePadding(),
            color = palette.surface,
            shape = RoundedCornerShape(22.dp),
            border = BorderStroke(1.dp, palette.border),
            shadowElevation = 16.dp
        ) {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Новый эксперимент", color = palette.text, style = MaterialTheme.typography.headlineSmall)
                        Text("Создаётся отдельная среда с собственным ключом.", color = palette.muted, style = MaterialTheme.typography.bodySmall)
                    }
                    TextButton(onClick = onDismiss, enabled = !busy) { Text("Закрыть", color = palette.muted) }
                }
                OutlinedTextField(
                    value = name, onValueChange = { name = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Название") },
                    placeholder = { Text("Например, Мир №1") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp)
                )
                OutlinedTextField(
                    value = token, onValueChange = { token = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("API-ключ Google AI Studio") },
                    singleLine = true,
                    visualTransformation = if (showToken) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    trailingIcon = { TextButton(onClick = { showToken = !showToken }) { Text(if (showToken) "Скрыть" else "Показать") } },
                    shape = RoundedCornerShape(12.dp)
                )
                OutlinedButton(
                    onClick = {
                        scope.launch {
                            discovering = true
                            discoveryMessage = "Запрашиваем модели у Google…"
                            try {
                                models = GeminiApi.listModels(token.trim())
                                if (models.isEmpty()) discoveryMessage = "Google не вернул моделей с поддержкой generateContent."
                                else {
                                    if (model !in models.map { it.id }) model = models.first().id
                                    discoveryMessage = "Получено моделей: " + models.size + ". Это реальный список API."
                                }
                            } catch (error: Exception) {
                                discoveryMessage = "Не удалось получить список: " + (error.message ?: "ошибка сети")
                            } finally { discovering = false }
                        }
                    },
                    enabled = token.isNotBlank() && !discovering && !busy,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(if (discovering) "Загрузка списка…" else "Загрузить доступные модели")
                }
                Box {
                    OutlinedButton(
                        onClick = { expanded = true },
                        enabled = models.isNotEmpty() && !busy,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(if (model.isBlank()) "Выбрать модель" else model, color = palette.text)
                    }
                    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                        models.forEach { option ->
                            DropdownMenuItem(
                                text = {
                                    Column {
                                        Text(option.displayName)
                                        Text(option.id, color = palette.muted, style = MaterialTheme.typography.labelSmall)
                                    }
                                },
                                onClick = { model = option.id; expanded = false }
                            )
                        }
                    }
                }
                Text(discoveryMessage, color = if (discoveryMessage.startsWith("Не удалось")) palette.error else palette.muted,
                    style = MaterialTheme.typography.bodySmall)
                if (serverMessage.isNotBlank()) Text(serverMessage, color = palette.error, style = MaterialTheme.typography.bodySmall)
                Surface(color = palette.elevated, shape = RoundedCornerShape(12.dp)) {
                    Text(
                        "Перед созданием приложение выполнит настоящий запрос к выбранной модели. Ключ сохранится только после успешной проверки.",
                        Modifier.padding(12.dp), color = palette.muted, style = MaterialTheme.typography.bodySmall
                    )
                }
                Button(
                    onClick = { onCreate(name, token, model) },
                    enabled = !busy && token.isNotBlank() && model.isNotBlank(),
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    shape = RoundedCornerShape(13.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = palette.cyan, contentColor = Color(0xFF061316))
                ) {
                    Text(if (busy) "Проверяем подключение…" else "Проверить API и создать")
                }
            }
        }
    }
}

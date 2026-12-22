package world.empty.app

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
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
                item.optString("model", GeminiApi.MODEL_ID), item.optLong("created"))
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
    var name by remember { mutableStateOf("") }
    var token by remember { mutableStateOf("") }
    var model by remember { mutableStateOf(GeminiApi.MODEL_ID) }
    var showToken by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Column(Modifier.weight(1f).fillMaxWidth().padding(16.dp)) {
            Text("EMPTY WORLD", color = Color(0xFFE3B341), style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.height(8.dp))
            Text(if (activeTab) "Эксперименты" else "Настройки", style = MaterialTheme.typography.headlineMedium)
            if (activeTab) {
                Text("Каждый эксперимент — отдельный виртуальный компьютер и отдельная личность ИИ.", color = Color(0xFF8B949E))
                Spacer(Modifier.height(18.dp))
                Button(onClick = { showCreate = true }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) { Text("＋  Создать новый эксперимент") }
                Spacer(Modifier.height(14.dp))
                if (experiments.isEmpty()) {
                    Text("Пока нет экспериментов. Создай первый — для него будет отдельный API-токен и Linux-среда.", color = Color(0xFF8B949E))
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(experiments, key = { it.id }) { item ->
                            Card(Modifier.fillMaxWidth().clickable { onSelect(item) }, colors = CardDefaults.cardColors(containerColor = Color(0xFF12161C)), shape = RoundedCornerShape(16.dp)) {
                                Column(Modifier.padding(16.dp)) {
                                    Text(item.name, style = MaterialTheme.typography.titleMedium)
                                    Text("Модель: ${item.modelId}", color = Color(0xFF8B949E), style = MaterialTheme.typography.bodySmall)
                                    Text("Открыть эксперимент  →", color = Color(0xFFE3B341), style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    }
                }
            } else {
                Text("Общие настройки приложения", color = Color(0xFF8B949E))
                Spacer(Modifier.height(12.dp))
                Text("API-токены хранятся отдельно для каждого эксперимента в Android Keystore. Настройки Linux, модели, браузера и MAX находятся внутри выбранного эксперимента.")
            }
            if (message.isNotBlank()) Text(message, color = Color(0xFFD29922), modifier = Modifier.padding(top = 12.dp))
        }
        NavigationBar(containerColor = Color(0xFF12161C)) {
            NavigationBarItem(selected = activeTab, onClick = onExperiments, icon = { Text("◉") }, label = { Text("Эксперименты") })
            NavigationBarItem(selected = !activeTab, onClick = onSettings, icon = { Text("⚙") }, label = { Text("Настройки") })
        }
    }
    if (showCreate) {
        AlertDialog(
            onDismissRequest = { if (!busy) showCreate = false },
            title = { Text("Новый эксперимент") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(name, { name = it }, label = { Text("Название эксперимента") }, singleLine = true)
                    OutlinedTextField(token, { token = it }, label = { Text("API-токен Google AI Studio") }, singleLine = true,
                        visualTransformation = if (showToken) androidx.compose.ui.text.input.VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = { TextButton(onClick = { showToken = !showToken }) { Text(if (showToken) "Скрыть" else "Показать") } })
                    OutlinedTextField(model, { model = it }, label = { Text("ID модели Gemini") }, singleLine = true)
                    Text("Токен проверяется перед созданием. Для каждого эксперимента создаётся собственное защищённое хранилище.", color = Color(0xFF8B949E), style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = { Button(enabled = !busy && token.isNotBlank() && model.isNotBlank(), onClick = { onCreate(name, token, model) }) { Text(if (busy) "Проверка…" else "Проверить и создать") } },
            dismissButton = { TextButton(enabled = !busy, onClick = { showCreate = false }) { Text("Отмена") } }
        )
    }
}

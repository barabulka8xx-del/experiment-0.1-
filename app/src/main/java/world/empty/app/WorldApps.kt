package world.empty.app

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

@Composable
fun ProfileScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val linux = remember { LinuxEnvironment(context) }
    val scope = rememberCoroutineScope()
    var output by remember { mutableStateOf(linux.readinessReport()) }
    var busy by remember { mutableStateOf(false) }
    var installed by remember { mutableStateOf(linux.installedPackages()) }
    val catalog = listOf(
        "python3" to "Python 3 — запуск скриптов",
        "python3-pip" to "pip — установка Python-пакетов",
        "git" to "Git — работа с репозиториями",
        "nano" to "Nano — простой текстовый редактор",
        "vim" to "Vim — редактор в терминале",
        "build-essential" to "C/C++ — компиляторы и инструменты сборки",
        "nodejs" to "Node.js — среда JavaScript",
        "npm" to "npm — менеджер пакетов Node.js",
        "htop" to "htop — монитор процессов",
        "unzip" to "unzip — распаковка ZIP"
    )
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        TextButton(onClick = onBack) { Text("Назад") }
        Text("Профиль", style = MaterialTheme.typography.headlineMedium)
        Text("Linux-инструменты и дополнительные материалы", style = MaterialTheme.typography.titleMedium)
        Text(if (linux.isInstalled()) "Базовая Debian arm64 установлена" else "Linux ещё не установлена")
        Text(linux.readinessReport(), style = MaterialTheme.typography.bodySmall)
        Button(enabled = linux.isInstalled() && !busy, onClick = {
            scope.launch {
                busy = true
                output = "Обновление Linux…"
                try { output = linux.updatePackages(); installed = linux.installedPackages() }
                catch (e: Exception) { output = "Ошибка обновления: " + (e.message ?: "неизвестная ошибка") }
                finally { busy = false }
            }
        }, modifier = Modifier.fillMaxWidth()) { Text("Обновить Linux") }
        Text("Каталог устанавливается только по выбору пользователя. Пропуск необязательных пакетов не блокирует эксперимент.")
        Spacer(Modifier.height(12.dp))
        catalog.forEach { (pkg, description) ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column(Modifier.weight(1f)) {
                    Text(pkg, style = MaterialTheme.typography.titleSmall)
                    Text(description, style = MaterialTheme.typography.bodySmall)
                    Text(if (pkg in installed) "Установлено" else "Не установлено", style = MaterialTheme.typography.labelSmall)
                }
                if (pkg in installed) {
                    if (pkg in setOf("python3", "python3-pip", "git", "nano", "vim", "build-essential", "nodejs", "npm", "htop", "unzip")) {
                        OutlinedButton(enabled = !busy, onClick = {
                            scope.launch {
                                busy = true
                                output = "Удаление $pkg…"
                                try {
                                    output = linux.removePackages(listOf(pkg))
                                    installed = linux.installedPackages()
                                } catch (e: Exception) { output = "Ошибка удаления: " + (e.message ?: "неизвестная ошибка") }
                                finally { busy = false }
                            }
                        }) { Text("Удалить") }
                    } else {
                        Text("Установлено", style = MaterialTheme.typography.labelSmall)
                    }
                } else {
                    Button(enabled = linux.isInstalled() && !busy, onClick = {
                        scope.launch {
                            busy = true
                            output = "Установка $pkg…"
                            try {
                                output = linux.installPackages(listOf(pkg))
                                installed = linux.installedPackages()
                            } catch (e: Exception) { output = "Ошибка: " + (e.message ?: "неизвестная ошибка") }
                            finally { busy = false }
                        }
                    }) { Text("Установить") }
                }
            }
            Divider()
        }
        Spacer(Modifier.height(8.dp))
        Text(output, style = MaterialTheme.typography.bodySmall)
        Text("Размер загрузки и место после установки зависят от зависимостей; APT сообщает фактический расчёт при установке. Проверяется квота EMPTY WORLD 35 ГБ.")
    }
}

@Composable
fun MaxSimulatorScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("empty_world_max_sim", Context.MODE_PRIVATE) }
    val messages = remember {
        mutableStateListOf<String>().apply {
            val saved = prefs.getString("messages", null)
            if (saved != null) try {
                val arr = JSONArray(saved)
                for (i in 0 until arr.length()) add(arr.optString(i))
            } catch (_: Exception) {}
            if (isEmpty()) add("Система · Это локальный симулятор MAX. Все аккаунты и сообщения вымышлены.")
        }
    }
    var draft by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        TextButton(onClick = onBack) { Text("Назад") }
        Text("MAX · виртуальная социальная сеть", style = MaterialTheme.typography.titleLarge)
        Text("Тестовые профили и сообщения существуют только внутри EMPTY WORLD.")
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
            messages.forEach { Text(it, modifier = Modifier.padding(vertical = 6.dp)) }
        }
        OutlinedTextField(draft, { draft = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Сообщение в симулятор") })
        Button(enabled = draft.isNotBlank(), onClick = {
            messages.add("Вы · ${draft.trim()}")
            prefs.edit().putString("messages", JSONArray(messages).toString()).apply()
            draft = ""
        }, modifier = Modifier.fillMaxWidth()) { Text("Отправить в симулятор") }
    }
}

@Composable
fun MessengerScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("empty_world_messenger", Context.MODE_PRIVATE) }
    val messages = remember {
        mutableStateListOf<String>().apply {
            try {
                val arr = JSONArray(prefs.getString("messages", "[]"))
                for (i in 0 until arr.length()) add(arr.optString(i))
            } catch (_: Exception) {}
        }
    }
    var draft by remember { mutableStateOf("") }
    var sender by remember { mutableStateOf("Человек") }
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        TextButton(onClick = onBack) { Text("Назад") }
        Text("Мессенджер EMPTY WORLD", style = MaterialTheme.typography.titleLarge)
        Text("Локальная переписка сохраняется на устройстве. Реальные сообщения наружу не отправляются.")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = sender == "Человек", onClick = { sender = "Человек" }, label = { Text("Человек") })
            FilterChip(selected = sender == "ИИ", onClick = { sender = "ИИ" }, label = { Text("ИИ") })
        }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
            messages.forEach { Text(it, modifier = Modifier.padding(vertical = 6.dp)) }
        }
        OutlinedTextField(draft, { draft = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Текст сообщения") })
        Button(enabled = draft.isNotBlank(), onClick = {
            messages.add("$sender · ${draft.trim()}")
            prefs.edit().putString("messages", JSONArray(messages).toString()).apply()
            draft = ""
        }, modifier = Modifier.fillMaxWidth()) { Text("Добавить сообщение") }
    }
}

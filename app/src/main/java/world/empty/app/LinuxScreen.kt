package world.empty.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

@Composable
fun LinuxScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val linux = remember { LinuxEnvironment(context) }
    val scope = rememberCoroutineScope()
    var installed by remember { mutableStateOf(linux.isInstalled()) }
    var command by remember { mutableStateOf("uname -a && cat /etc/os-release") }
    var output by remember { mutableStateOf("EMPTY WORLD Linux · Debian arm64\nПроверка локальной Linux-среды…") }
    var busy by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = onBack) { Text("Назад") }
            Text("Локальный Linux", style = MaterialTheme.typography.titleLarge)
        }
        Text("Debian arm64 · PRoot · работает на процессоре телефона", style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(8.dp))
        Text("Rootfs: " + if (installed) "установлен" else "не установлен")
        Text("Размер rootfs: ${"%.1f".format(linux.storageBytes() / 1048576.0)} МБ")
        if (!installed) {
            Button(
                enabled = !busy && linux.engineAvailable(),
                onClick = {
                    scope.launch {
                        busy = true
                        output = "Подготовка Linux…"
                        try {
                            linux.install { output = it }
                            installed = true
                            output = "Debian arm64 установлен локально. Выполните uname -a для проверки."
                        } catch (e: Exception) {
                            output = "Ошибка установки: ${e.message}"
                        } finally { busy = false }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (busy) "Установка…" else "Скачать и установить Debian") }
            if (!linux.engineAvailable()) {
                Text("PRoot engine не найден в APK. Сборка должна включать нативные библиотеки arm64.", color = MaterialTheme.colorScheme.error)
            }
        } else {
            OutlinedTextField(
                value = command,
                onValueChange = { command = it },
                label = { Text("Команда Linux") },
                modifier = Modifier.fillMaxWidth(),
                minLines = 2
            )
            Button(
                enabled = !busy && command.isNotBlank(),
                onClick = {
                    scope.launch {
                        busy = true
                        try { output = linux.run(command) }
                        catch (e: Exception) { output = "Ошибка: ${e.message}" }
                        finally { busy = false }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (busy) "Выполняется…" else "Выполнить команду") }
        }
        Spacer(Modifier.height(10.dp))
        Text("Вывод", style = MaterialTheme.typography.titleSmall)
        Box(
            Modifier.fillMaxWidth().weight(1f).background(Color(0xFF101820)).padding(12.dp)
        ) {
            Text(
                output,
                color = Color(0xFFE0F2E9),
                fontFamily = FontFamily.Monospace,
                modifier = Modifier.verticalScroll(rememberScrollState())
            )
        }
        Text("Команды запускаются внутри Debian rootfs. Это userspace поверх ядра Android, не отдельная виртуальная машина.", style = MaterialTheme.typography.labelSmall)
    }
}

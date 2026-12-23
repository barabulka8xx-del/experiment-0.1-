package world.empty.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

@Composable
fun ProfileScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val linux = remember { LinuxEnvironment(context) }
    val scope = rememberCoroutineScope()
    var output by remember { mutableStateOf(linux.readinessReport()) }
    var busy by remember { mutableStateOf(false) }
    var installed by remember { mutableStateOf(linux.installedPackages()) }
    var previewPackage by remember { mutableStateOf("") }
    var previewOutput by remember { mutableStateOf("") }
    val catalog = listOf(
        "python3" to "Python 3 · запуск скриптов",
        "python3-pip" to "pip · установка Python-пакетов",
        "git" to "Git · контроль версий",
        "nano" to "Nano · простой текстовый редактор",
        "vim" to "Vim · редактор в терминале",
        "build-essential" to "C/C++ · компиляторы и инструменты сборки",
        "nodejs" to "Node.js · среда JavaScript",
        "npm" to "npm · менеджер пакетов Node.js",
        "htop" to "htop · монитор процессов",
        "unzip" to "unzip · распаковка ZIP",
        "zip" to "zip · создание ZIP",
        "dnsutils" to "DNS · сетевые утилиты",
        "iproute2" to "iproute2 · маршруты и интерфейсы",
        "iputils-ping" to "ping · проверка доступности узлов",
        "curl" to "curl · HTTP/HTTPS диагностика",
        "wget" to "wget · загрузка файлов",
        "procps" to "procps · процессы и системные сведения"
    )
    val removable = setOf("python3", "python3-pip", "git", "nano", "vim", "build-essential", "nodejs", "npm", "htop", "unzip", "zip", "procps", "less", "file", "dnsutils")
    Column(
        Modifier.fillMaxSize().background(EmptyWorldPalette.background)
            .statusBarsPadding().navigationBarsPadding().imePadding()
            .verticalScroll(rememberScrollState()).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(13.dp)
    ) {
        TextButton(onClick = onBack) { Text("← Назад", color = EmptyWorldPalette.muted) }
        Text("Инструменты Linux", color = EmptyWorldPalette.text, style = MaterialTheme.typography.headlineSmall)
        Text("Linux-инструменты и дополнительные материалы", color = EmptyWorldPalette.muted)
        Text("Установка выполняется из официальных Debian APT-репозиториев; размер и зависимости нужно проверять APT dry-run перед подтверждением.", color = EmptyWorldPalette.muted, style = MaterialTheme.typography.bodySmall)
        Surface(
            Modifier.fillMaxWidth(),
            color = EmptyWorldPalette.surface,
            shape = RoundedCornerShape(17.dp),
            border = BorderStroke(1.dp, EmptyWorldPalette.border)
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (linux.isInstalled()) "Debian arm64 · установлена" else "Linux ещё не установлена",
                    color = if (linux.isInstalled()) EmptyWorldPalette.success else EmptyWorldPalette.error,
                    style = MaterialTheme.typography.titleMedium)
                Text(linux.readinessReport(), color = EmptyWorldPalette.muted, style = MaterialTheme.typography.bodySmall)
                Button(
                    enabled = linux.isInstalled() && !busy,
                    onClick = {
                        scope.launch {
                            busy = true
                            output = "APT: выполняется обновление индексов…"
                            try {
                                output = linux.updatePackages()
                                installed = linux.installedPackages()
                            } catch (e: Exception) {
                                output = "Ошибка обновления: " + (e.message ?: "неизвестная ошибка")
                            } finally { busy = false }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = EmptyWorldPalette.cyan, contentColor = Color(0xFF061316))
                ) { Text(if (busy) "Выполняется…" else "Обновить индексы и пакеты") }
            }
        }
        Text("ДОПОЛНИТЕЛЬНЫЙ КАТАЛОГ", color = EmptyWorldPalette.muted, style = MaterialTheme.typography.labelSmall)
        catalog.forEach { (pkg, description) ->
            Surface(
                Modifier.fillMaxWidth(),
                color = EmptyWorldPalette.surface,
                shape = RoundedCornerShape(15.dp),
                border = BorderStroke(1.dp, EmptyWorldPalette.border)
            ) {
                Row(Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(description, color = EmptyWorldPalette.text, style = MaterialTheme.typography.titleSmall)
                        Text(pkg, color = EmptyWorldPalette.muted, style = MaterialTheme.typography.labelSmall)
                        Text(if (pkg in installed) "УСТАНОВЛЕНО" else "НЕ УСТАНОВЛЕНО",
                            color = if (pkg in installed) EmptyWorldPalette.success else EmptyWorldPalette.muted,
                            style = MaterialTheme.typography.labelSmall)
                    }
                    if (pkg in installed && pkg in removable) {
                        OutlinedButton(enabled = !busy, onClick = {
                            scope.launch {
                                busy = true
                                output = "APT: удаление $pkg…"
                                try {
                                    output = linux.removePackages(listOf(pkg))
                                    installed = linux.installedPackages()
                                } catch (e: Exception) {
                                    output = "Ошибка удаления: " + (e.message ?: "неизвестная ошибка")
                                } finally { busy = false }
                            }
                        }) { Text("Удалить") }
                    } else if (pkg in installed) {
                        Text("Системный пакет", color = EmptyWorldPalette.muted, style = MaterialTheme.typography.labelSmall)
                    } else {
                        Column(horizontalAlignment = androidx.compose.ui.Alignment.End) {
                            TextButton(enabled = linux.isInstalled() && !busy, onClick = {
                                scope.launch {
                                    busy = true
                                    try {
                                        previewOutput = linux.previewInstallPackages(listOf(pkg))
                                        previewPackage = pkg
                                        output = "APT DRY-RUN · $pkg\n" + previewOutput
                                    } catch (e: Exception) {
                                        previewPackage = ""
                                        output = "Ошибка APT dry-run: " + (e.message ?: "неизвестная ошибка")
                                    } finally { busy = false }
                                }
                            }) { Text("Рассчитать") }
                            Button(enabled = linux.isInstalled() && !busy && previewPackage == pkg, onClick = {
                                scope.launch {
                                    busy = true
                                    output = "APT: установка $pkg…"
                                    try {
                                        output = linux.installPackages(listOf(pkg))
                                        installed = linux.installedPackages()
                                        previewPackage = ""
                                        previewOutput = ""
                                    } catch (e: Exception) {
                                        output = "Ошибка установки: " + (e.message ?: "неизвестная ошибка")
                                    } finally { busy = false }
                                }
                            }, colors = ButtonDefaults.buttonColors(containerColor = EmptyWorldPalette.cyan, contentColor = Color(0xFF061316))) {
                                Text(if (previewPackage == pkg) "Подтвердить" else "Сначала расчёт")
                            }
                        }
                    }
                }
            }
        }
        Surface(
            Modifier.fillMaxWidth(),
            color = EmptyWorldPalette.elevated,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, EmptyWorldPalette.border)
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("РЕЗУЛЬТАТ APT", color = EmptyWorldPalette.muted, style = MaterialTheme.typography.labelSmall)
                Text(output, color = EmptyWorldPalette.muted, style = MaterialTheme.typography.bodySmall,
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
                Text("Для установки сначала выполняется APT dry-run по текущим репозиториям и зависимостям. Кнопка подтверждения становится доступна только после успешного расчёта.",
                    color = EmptyWorldPalette.muted, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

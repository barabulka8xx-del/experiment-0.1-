package world.empty.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = filesDir.resolve("empty-world")
        root.mkdirs()
        val budget = StorageBudget(root)
        setContent {
            MaterialTheme {
                Surface(Modifier.fillMaxSize()) {
                    SetupScreen(budget.usedBytes(), budget.limitBytes())
                }
            }
        }
    }
}

@Composable
private fun SetupScreen(usedBytes: Long, limitBytes: Long) {
    var token by remember { mutableStateOf("") }
    var message by remember {
        mutableStateOf("Введите API-токен. Подключение провайдера будет добавлено следующим этапом.")
    }
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Text("EMPTY WORLD", style = MaterialTheme.typography.headlineLarge)
        Spacer(Modifier.height(8.dp))
        Text("Локальный эксперимент на этом телефоне")
        Spacer(Modifier.height(28.dp))
        OutlinedTextField(
            value = token,
            onValueChange = { token = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("API-токен") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
        )
        Spacer(Modifier.height(12.dp))
        Button(
            onClick = {
                message = if (token.isBlank()) "Сначала введите токен."
                else "Проверка API ещё не подключена. Токен не отправлялся и не сохранялся."
            },
            modifier = Modifier.fillMaxWidth()
        ) { Text("Проверить и войти") }
        Spacer(Modifier.height(16.dp))
        Text(message, style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(28.dp))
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

private fun formatGiB(bytes: Long): String =
    String.format("%.2f", bytes.toDouble() / (1024.0 * 1024.0 * 1024.0))

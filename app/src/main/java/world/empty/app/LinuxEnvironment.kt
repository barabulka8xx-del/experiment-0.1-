package world.empty.app

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import java.io.BufferedInputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream

class LinuxEnvironment(private val context: Context, experimentId: String = "default") {
    private val safeExperimentId = experimentId.replace(Regex("[^A-Za-z0-9_-]"), "_").take(48)
    private val root = File(context.filesDir, "empty-world/experiments/$safeExperimentId/linux/debian")
    private val marker = File(root, ".empty-world-installed")
    private val proot = File(context.applicationInfo.nativeLibraryDir, "libproot.so")
    private val loader = File(context.applicationInfo.nativeLibraryDir, "libproot-loader.so")
    private val quota = StorageBudget(File(context.filesDir, "empty-world"))

    fun isInstalled(): Boolean = marker.isFile && File(root, "bin/sh").exists()
    fun engineAvailable(): Boolean = proot.canExecute() && loader.isFile

    suspend fun install(onProgress: (String) -> Unit = {}) = withContext(Dispatchers.IO) {
        check(engineAvailable()) { "В этой сборке отсутствует PRoot engine. Переустановите APK, собранный GitHub Actions." }
        check(quota.canAllocate(220L * 1024 * 1024)) { "Недостаточно места в квоте EMPTY WORLD 35 ГБ." }
        root.parentFile?.mkdirs()
        val archive = File(root.parentFile, "debian-rootfs.tar.gz")
        val url = URL("https://github.com/debuerreotype/docker-debian-artifacts/raw/dist-arm64v8/stable/oci/blobs/rootfs.tar.gz")
        val connection = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 20000
            readTimeout = 60000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "EMPTY-WORLD/0.4")
        }
        try {
            connection.connect()
            check(connection.responseCode in 200..299) { "Не удалось скачать Debian rootfs: HTTP ${connection.responseCode}" }
            val expected = connection.contentLengthLong
            connection.inputStream.use { input ->
                archive.outputStream().buffered().use { output ->
                    val buffer = ByteArray(128 * 1024)
                    var total = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        check(quota.canAllocate(total + 220L * 1024 * 1024)) { "Загрузка остановлена: превышается лимит 35 ГБ." }
                        output.write(buffer, 0, count)
                        if (expected > 0) onProgress("Скачивание Debian: ${total / (1024 * 1024)} МБ из ${expected / (1024 * 1024)} МБ · ${(total * 100 / expected).coerceIn(0, 100)}%")
                    }
                }
            }
        } finally {
            connection.disconnect()
        }
        onProgress("Распаковка Debian rootfs…")
        val staging = File(root.parentFile, "debian-staging")
        staging.deleteRecursively()
        staging.mkdirs()
        try {
            TarArchiveInputStream(GZIPInputStream(BufferedInputStream(archive.inputStream()))).use { tar ->
                while (true) {
                    val entry = tar.nextTarEntry ?: break
                    val target = File(staging, entry.name).canonicalFile
                    check(target.toPath().startsWith(staging.canonicalFile.toPath())) { "Недопустимый путь в архиве Debian." }
                    when {
                        entry.isDirectory -> target.mkdirs()
                        entry.isSymbolicLink -> {
                            target.parentFile?.mkdirs()
                            android.system.Os.symlink(entry.linkName, target.absolutePath)
                        }
                        entry.isLink -> {
                            val link = File(staging, entry.linkName).canonicalFile
                            check(link.toPath().startsWith(staging.canonicalFile.toPath()))
                            target.parentFile?.mkdirs()
                            if (link.exists()) android.system.Os.link(link.absolutePath, target.absolutePath)
                        }
                        entry.isFile -> {
                            target.parentFile?.mkdirs()
                            target.outputStream().buffered().use { out -> tar.copyTo(out) }
                            if ((entry.mode and 0b001001001) != 0) target.setExecutable(true, false)
                        }
                    }
                }
            }
            check(File(staging, "bin/sh").exists()) { "Архив Debian распакован некорректно: /bin/sh не найден." }
            File(staging, "etc/resolv.conf").apply {
                parentFile?.mkdirs()
                writeText("nameserver 1.1.1.1\nnameserver 8.8.8.8\n")
            }
            marker.delete()
            root.deleteRecursively()
            check(staging.renameTo(root)) { "Не удалось переместить rootfs в рабочую папку." }
            marker.writeText("Debian arm64 rootfs installed\n")
            onProgress("Debian установлен.")
        } catch (error: Exception) {
            staging.deleteRecursively()
            throw error
        } finally {
            archive.delete()
        }
    }

    suspend fun run(command: String): String = withContext(Dispatchers.IO) {
        require(isInstalled()) { "Сначала установите Debian." }
        require(command.isNotBlank()) { "Введите команду." }
        val process = ProcessBuilder(
            proot.absolutePath,
            "--link2symlink", "-0", "-r", root.absolutePath,
            "-b", "/dev", "-b", "/proc", "-b", "/sys",
            "-w", "/root", "/usr/bin/env", "-i",
            "HOME=/root", "USER=root", "PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin",
            "TERM=xterm-256color", "LANG=C.UTF-8", "/bin/sh", "-c", command
        ).redirectErrorStream(true).apply {
            environment()["PROOT_LOADER"] = loader.absolutePath
        }.start()
        val output = process.inputStream.bufferedReader().use { it.readText() }
        val finished = process.waitFor()
        (output + if (finished != 0) "\n[exit code: $finished]" else "").takeLast(24000)
    }

    fun installedPackages(): Set<String> {
        val status = File(root, "var/lib/dpkg/status")
        if (!status.isFile) return emptySet()
        val text = try { status.readText() } catch (_: Exception) { return emptySet() }
        return text.split("\n\n").mapNotNull { stanza ->
            val name = Regex("(?m)^Package: (.+)$").find(stanza)?.groupValues?.get(1)
            val state = Regex("(?m)^Status: (.+)$").find(stanza)?.groupValues?.get(1)
            if (name != null && state?.endsWith(" installed") == true) name else null
        }.toSet()
    }

    suspend fun installPackages(packages: List<String>): String {
        require(isInstalled()) { "Сначала установите базовую Debian-среду." }
        val allowed = setOf("python3", "python3-pip", "git", "nano", "vim", "build-essential",
            "nodejs", "npm", "htop", "unzip", "zip", "procps", "less", "file",
            "iproute2", "iputils-ping", "dnsutils", "curl", "wget", "ca-certificates", "psmisc", "lsof", "tree", "rsync", "strace")
        require(packages.isNotEmpty() && packages.all { it in allowed }) { "В каталоге есть неизвестный пакет." }
        check(quota.canAllocate(512L * 1024 * 1024)) {
            "Недостаточно свободного места в квоте EMPTY WORLD 35 ГБ для безопасной установки пакетов."
        }
        val names = packages.distinct().joinToString(" ")
        val result = run("apt-get update && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends $names")
        check(result.endsWith("[exit code: 0]")) { "Установка пакетов завершилась ошибкой: $result" }
        check(quota.canAllocate(0L)) { "После установки превышена квота EMPTY WORLD 35 ГБ." }
        return result
    }

    suspend fun updatePackages(): String {
        require(isInstalled()) { "Сначала установите базовую Debian-среду." }
        val result = run("apt-get update && DEBIAN_FRONTEND=noninteractive apt-get upgrade -y")
        check(result.endsWith("[exit code: 0]")) { "Обновление Linux завершилось ошибкой: $result" }
        return result
    }

    suspend fun removePackages(packages: List<String>): String {
        require(isInstalled()) { "Сначала установите базовую Debian-среду." }
        val removable = setOf("python3", "python3-pip", "git", "nano", "vim", "build-essential",
            "nodejs", "npm", "htop", "unzip", "zip", "procps", "less", "file", "dnsutils")
        require(packages.isNotEmpty() && packages.all { it in removable }) {
            "Этот пакет нельзя удалять из каталога дополнительных материалов."
        }
        val names = packages.distinct().joinToString(" ")
        val result = run("DEBIAN_FRONTEND=noninteractive apt-get remove -y $names")
        check(result.endsWith("[exit code: 0]")) { "Удаление пакета завершилось ошибкой: $result" }
        return result
    }

    fun readinessReport(): String {
        val arch = android.os.Build.SUPPORTED_ABIS.firstOrNull() ?: "неизвестно"
        val memory = context.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
        val info = android.app.ActivityManager.MemoryInfo()
        memory.getMemoryInfo(info)
        val free = context.filesDir.usableSpace
        val installed = isInstalled()
        val network = context.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
        val online = network.activeNetwork != null
        return buildString {
            appendLine("Linux: ${if (installed) "установлена" else "не установлена"}")
            appendLine("Архитектура устройства: $arch")
            appendLine("Доступная RAM: ${info.availMem / (1024 * 1024)} МБ")
            appendLine("Свободное место раздела приложения: ${free / (1024 * 1024)} МБ")
            appendLine("Сеть: ${if (online) "подключена" else "нет активного подключения"}")
            appendLine("Фактический размер Debian: ${storageBytes() / (1024 * 1024)} МБ")
            appendLine(if (installed && arch.contains("arm64") && online) "Можно запускать эксперимент (проверка базовой готовности)." else "Нужно исправить: проверьте Linux, ARM64 и подключение к сети.")
            appendLine("Примечание: это Linux userspace поверх ядра Android, не отдельная виртуальная машина.")
        }
    }

    fun storageBytes(): Long = if (root.exists()) root.walkTopDown().filter { it.isFile }.sumOf { it.length() } else 0L
}

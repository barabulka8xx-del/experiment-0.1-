package world.empty.app

import android.content.Context
import android.system.Os
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import java.io.BufferedInputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream

class LinuxEnvironment(private val context: Context, experimentId: String = "default") {
    private val safeExperimentId = experimentId.replace(Regex("[^A-Za-z0-9_-]"), "_").take(48)
    private val root = File(context.filesDir, "empty-world/experiments/$safeExperimentId/linux/debian")
    private val marker = File(root, ".empty-world-installed")
    private val prefs = context.getSharedPreferences("empty_world_experiment_$safeExperimentId", Context.MODE_PRIVATE)
    private val proot = File(context.applicationInfo.nativeLibraryDir, "libproot.so")
    private val loader = File(context.applicationInfo.nativeLibraryDir, "libproot-loader.so")
    private val quota = StorageBudget(File(context.filesDir, "empty-world"), listOf(context.cacheDir))

    fun isInstalled(): Boolean = marker.isFile && File(root, "bin/sh").exists()
    fun engineAvailable(): Boolean = proot.canExecute() && loader.isFile

    suspend fun install(onProgress: (String) -> Unit = {}) = withContext(Dispatchers.IO) {
        check(engineAvailable()) { "В этой сборке отсутствует PRoot engine. Переустановите APK из GitHub Actions." }
        check(quota.canAllocate(220L * 1024 * 1024)) { "Недостаточно места в квоте EMPTY WORLD 35 ГБ." }
        check(context.filesDir.usableSpace >= 250L * 1024 * 1024) { "Недостаточно реального свободного места в памяти телефона для установки Debian." }
        val parent = root.parentFile ?: error("Не удалось определить каталог Linux.")
        check(parent.mkdirs() || parent.isDirectory) { "Не удалось создать каталог Linux." }
        val archive = File(parent, "debian-rootfs.tar.gz")
        val staging = File(parent, "debian-staging")
        archive.delete()
        staging.deleteRecursively()
        try {
            val url = URL("https://github.com/debuerreotype/docker-debian-artifacts/raw/dist-arm64v8/stable/oci/blobs/rootfs.tar.gz")
            val connection = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 20000
                readTimeout = 120000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "EMPTY-WORLD/0.58")
            }
            try {
                connection.connect()
                check(connection.responseCode in 200..299) {
                    "Не удалось скачать Debian rootfs: HTTP ${connection.responseCode}"
                }
                val expected = connection.contentLengthLong
                connection.inputStream.use { input ->
                    archive.outputStream().buffered().use { output ->
                        val buffer = ByteArray(128 * 1024)
                        var total = 0L
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            total += count
                            check(quota.canAllocate(0L)) {
                                "Загрузка остановлена: превышена квота EMPTY WORLD 35 ГБ."
                            }
                            output.write(buffer, 0, count)
                            if (expected > 0L) {
                                onProgress("Скачивание Debian: ${total / 1048576} / ${expected / 1048576} МБ · ${(total * 100 / expected).coerceIn(0, 100)}%")
                            } else {
                                onProgress("Скачивание Debian: ${total / 1048576} МБ")
                            }
                        }
                    }
                }
                check(archive.length() > 1024L * 1024L) { "Скачанный архив Debian слишком мал или пуст." }
                check(expected <= 0L || archive.length() == expected) { "Загрузка Debian оборвалась: размер архива не совпадает." }
            } finally {
                connection.disconnect()
            }

            onProgress("Проверка и распаковка Debian rootfs…")
            check(staging.mkdirs()) { "Не удалось создать временный каталог распаковки." }
            val directoryModes = mutableListOf<Pair<File, Int>>()
            val pendingLinks = mutableListOf<Pair<File, File>>()
            TarArchiveInputStream(GZIPInputStream(BufferedInputStream(archive.inputStream()))).use { tar ->
                while (true) {
                    val entry = tar.nextTarEntry ?: break
                    val target = safeArchiveTarget(staging, entry)
                    when {
                        entry.isDirectory -> {
                            check(target.mkdirs() || target.isDirectory) { "Не удалось создать каталог ${entry.name}." }
                            directoryModes += target to entry.mode
                        }
                        entry.isSymbolicLink -> {
                            check(target.parentFile?.mkdirs() != false) { "Не удалось создать каталог ссылки." }
                            Os.symlink(entry.linkName, target.absolutePath)
                        }
                        entry.isLink -> {
                            val source = safeArchiveName(staging, entry.linkName)
                            check(target.parentFile?.mkdirs() != false) { "Не удалось создать каталог hardlink." }
                            if (source.exists()) {
                                Os.link(source.absolutePath, target.absolutePath)
                            } else {
                                pendingLinks += target to source
                            }
                        }
                        entry.isFile -> {
                            check(quota.canAllocate(entry.size.coerceAtLeast(0L))) {
                                "Распаковка остановлена: не хватает места в квоте 35 ГБ."
                            }
                            check(target.parentFile?.mkdirs() != false) { "Не удалось создать каталог файла." }
                            target.outputStream().buffered().use { output -> tar.copyTo(output) }
                            runCatching { Os.chmod(target.absolutePath, entry.mode and 0x1FF) }
                        }
                    }
                    check(quota.canAllocate(0L)) { "Распаковка остановлена: превышена квота EMPTY WORLD 35 ГБ." }
                }
            }
            pendingLinks.forEach { (target, source) ->
                check(source.exists()) { "В архиве Debian отсутствует цель hardlink: ${source.name}" }
                Os.link(source.absolutePath, target.absolutePath)
            }
            directoryModes.asReversed().forEach { (directory, mode) ->
                runCatching { Os.chmod(directory.absolutePath, mode and 0x1FF) }
            }
            check(File(staging, "bin/sh").exists()) { "Архив Debian распакован некорректно: /bin/sh не найден." }
            File(staging, "etc/resolv.conf").apply {
                parentFile?.mkdirs()
                writeText("nameserver 1.1.1.1\nnameserver 8.8.8.8\n")
            }
            marker.delete()
            root.deleteRecursively()
            check(staging.renameTo(root)) { "Не удалось переместить Debian в рабочую папку." }
            marker.writeText("Debian arm64 rootfs installed\n")
            onProgress("Debian установлен. Проверяю запуск оболочки…")
            val checkOutput = run("printf 'EMPTY_WORLD_LINUX_OK\\n'").trim()
            check(checkOutput.contains("EMPTY_WORLD_LINUX_OK")) {
                "Debian распакован, но PRoot не смог запустить /bin/sh: $checkOutput"
            }
            onProgress("Debian установлен и оболочка успешно запущена.")
        } catch (error: Exception) {
            staging.deleteRecursively()
            marker.delete()
            throw error
        } finally {
            archive.delete()
            staging.deleteRecursively()
        }
    }

    suspend fun run(command: String): String = withContext(Dispatchers.IO) {
        require(isInstalled()) { "Сначала установите Debian." }
        require(command.isNotBlank()) { "Введите команду." }
        val outputDir = File(context.filesDir, "empty-world/tmp").apply { mkdirs() }
        val outputFile = File(outputDir, "linux-command-${System.nanoTime()}.log")
        val process = ProcessBuilder(
            proot.absolutePath,
            "--link2symlink", "-0", "-r", root.absolutePath,
            "-b", "/dev", "-b", "/proc", "-b", "/sys",
            "-w", "/root", "/usr/bin/env", "-i",
            "HOME=/root", "USER=root", "PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin",
            "TERM=xterm-256color", "LANG=C.UTF-8", "/bin/sh", "-c", command
        ).redirectErrorStream(true).redirectOutput(outputFile).apply {
            environment()["PROOT_LOADER"] = loader.absolutePath
        }.start()
        try {
            val finished = process.waitFor(120, TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
                process.waitFor(5, TimeUnit.SECONDS)
                throw IllegalStateException("Команда остановлена: превышено ограничение 120 секунд.")
            }
            val output = outputFile.inputStream().bufferedReader().use { it.readText() }.takeLast(24000)
            output + if (process.exitValue() != 0) "\n[exit code: ${process.exitValue()}]" else "\n[exit code: 0]"
        } finally {
            if (process.isAlive) process.destroyForcibly()
            outputFile.delete()
        }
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

    suspend fun previewInstallPackages(packages: List<String>): String {
        require(isInstalled()) { "Сначала установите базовую Debian-среду." }
        val allowed = setOf("python3", "python3-pip", "git", "nano", "vim", "build-essential", "nodejs", "npm", "htop", "unzip", "zip", "procps", "less", "file", "iproute2", "iputils-ping", "dnsutils", "curl", "wget", "ca-certificates", "psmisc", "lsof", "tree", "rsync", "strace")
        require(packages.isNotEmpty() && packages.all { it in allowed }) { "В каталоге есть неизвестный пакет." }
        val names = packages.distinct().joinToString(" ")
        val result = run("apt-get update && apt-get -s install --no-install-recommends $names")
        check(result.endsWith("[exit code: 0]")) { "APT dry-run не выполнен: $result" }
        return result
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
        require(isInstalled()) { "Сначала установите Debian." }
        val result = run("apt-get update && DEBIAN_FRONTEND=noninteractive apt-get upgrade -y")
        check(result.endsWith("[exit code: 0]")) { "Обновление Linux завершилось ошибкой: $result" }
        return result
    }

    suspend fun removePackages(packages: List<String>): String {
        require(isInstalled()) { "Сначала установите Debian." }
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
        val profile = prefs.getString("linux_profile", "не записан") ?: "не записан"
        val limitations = when (profile) {
            "minimal" -> "нет Python/pip, Git, компиляторов и Node.js; инструменты ставятся отдельно"
            "standard" -> "нет полноценных языковых сред и компиляторов; они устанавливаются отдельно"
            "extended" -> "это расширенный userspace, но не графический Linux desktop и не полноценная ВМ"
            else -> "профиль не записан; состав среды определяется установленными пакетами"
        }
        val network = context.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
        val capabilities = network.getNetworkCapabilities(network.activeNetwork)
        val online = capabilities != null &&
            capabilities.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            capabilities.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        return buildString {
            appendLine("Linux: ${if (installed) "установлена" else "не установлена"}")
            appendLine("Выбранный базовый комплект: $profile")
            appendLine("Ограничения комплекта: $limitations")
            appendLine("Архитектура устройства: $arch")
            appendLine("Доступная RAM: ${info.availMem / (1024 * 1024)} МБ")
            appendLine("Свободное место раздела приложения: ${free / (1024 * 1024)} МБ")
            appendLine("Сеть: ${if (online) "подключена" else "нет активного подключения"}")
            appendLine("Фактический размер Debian: ${storageBytes() / (1024 * 1024)} МБ")
            appendLine("Установленные дополнительные пакеты: " + installedPackages().sorted().joinToString(", ").ifBlank { "нет" })
            appendLine("Квота EMPTY WORLD: занято " + (quota.limitBytes() - quota.remainingBytes()) / (1024 * 1024) + " МБ из 35 ГБ; доступно в квоте " + quota.remainingBytes() / (1024 * 1024) + " МБ")
            appendLine(if (installed && arch.contains("arm64") && online && engineAvailable()) "Можно запускать эксперимент" else "Нужно исправить: проверьте Linux, PRoot engine, ARM64 и подключение к сети.")
            appendLine("Linux userspace работает поверх ядра Android через PRoot; отдельного ядра VM нет.")
        }
    }

    fun storageBytes(): Long = if (root.exists()) root.walkTopDown().filter { it.isFile }.sumOf { it.length() } else 0L

    private fun safeArchiveTarget(base: File, entry: TarArchiveEntry): File {
        val target = File(base, entry.name).canonicalFile
        check(target.toPath().startsWith(base.canonicalFile.toPath())) {
            "В архиве Debian обнаружен недопустимый путь: ${entry.name}"
        }
        return target
    }

    private fun safeArchiveName(base: File, name: String): File {
        val target = File(base, name).canonicalFile
        check(target.toPath().startsWith(base.canonicalFile.toPath())) {
            "В архиве Debian обнаружен недопустимый hardlink: $name"
        }
        return target
    }
}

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

class LinuxEnvironment(private val context: Context) {
    private val root = File(context.filesDir, "empty-world/linux/debian")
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
                        if (expected > 0) onProgress("Скачивание Debian: ${(total * 100 / expected).coerceIn(0, 100)}%")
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

    fun storageBytes(): Long = if (root.exists()) root.walkTopDown().filter { it.isFile }.sumOf { it.length() } else 0L
}

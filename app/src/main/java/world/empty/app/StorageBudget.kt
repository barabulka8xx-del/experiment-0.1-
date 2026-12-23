package world.empty.app

import java.io.File

/** Central app-private file quota. Includes the experiment tree and app cache files. */
class StorageBudget(
    private val root: File,
    private val additionalRoots: List<File> = emptyList(),
    private val limitBytes: Long = 35L * 1024L * 1024L * 1024L
) {
    fun usedBytes(): Long = (listOf(root) + additionalRoots)
        .distinctBy { it.absolutePath }
        .sumOf { directory ->
            if (!directory.exists()) 0L
            else directory.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        }

    fun remainingBytes(): Long = (limitBytes - usedBytes()).coerceAtLeast(0L)
    fun canAllocate(bytes: Long): Boolean = bytes >= 0L && bytes <= remainingBytes()
    fun limitBytes(): Long = limitBytes
}

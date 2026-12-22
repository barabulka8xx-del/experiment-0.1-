package world.empty.app

import java.io.File

/** Tracks the experiment's private on-device directory. */
class StorageBudget(
    private val root: File,
    private val limitBytes: Long = 35L * 1024L * 1024L * 1024L
) {
    fun usedBytes(): Long = root.walkTopDown()
        .filter { it.isFile }
        .sumOf { it.length() }

    fun remainingBytes(): Long = (limitBytes - usedBytes()).coerceAtLeast(0L)
    fun canAllocate(bytes: Long): Boolean = bytes >= 0L && bytes <= remainingBytes()
    fun limitBytes(): Long = limitBytes
}

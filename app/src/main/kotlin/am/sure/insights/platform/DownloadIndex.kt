package am.sure.insights.platform

import java.io.File

/**
 * Accessed under AndroidVault's monitor. Files contain encrypted downloads. Only file names,
 * byte counts and directory modification times are kept here. A read never changes write order.
 */
internal class DownloadIndex(
    private val folder: File,
    private val maxFiles: Int = 256,
    private val maxBytes: Long = 64L * 1024 * 1024,
) {
    private val sizes = linkedMapOf<File, Long>()
    private val stamps = mutableMapOf<File, Long>()
    private var used = 0L

    fun reset() {
        sizes.clear()
        stamps.clear()
        used = 0
    }

    private fun scanIfNeeded() {
        if (stamps.isNotEmpty() && stamps.all { (dir, recorded) -> dir.lastModified() == recorded }) return
        reset()
        stamps[folder] = folder.lastModified()
        if (!folder.exists()) return
        val files = checkNotNull(folder.listFiles()).flatMap { group ->
            if (group.isDirectory) {
                stamps[group] = group.lastModified()
                checkNotNull(group.listFiles()).filter { it.isFile }
            } else listOf(group)
        }
        for (file in files.sortedWith(compareBy<File> { it.lastModified() }.thenBy { it.path })) {
            val size = file.length()
            sizes[file] = size
            used += size
        }
    }

    fun replace(file: File, byteCount: Long, commit: () -> Unit) {
        // Reject a single oversized download before touching the last good files.
        check(byteCount in 1..maxBytes)
        try {
            scanIfNeeded()
            commit()
            check(file.isFile && file.length() == byteCount)
            used -= sizes.remove(file) ?: 0
            sizes[file] = byteCount
            used += byteCount
            stamps[folder] = folder.lastModified()
            val parent = checkNotNull(file.parentFile)
            stamps[parent] = parent.lastModified()
            val iterator = sizes.iterator()
            while (sizes.size > maxFiles || used > maxBytes) {
                val (oldest, bytes) = iterator.next()
                check(oldest.delete())
                val group = checkNotNull(oldest.parentFile)
                stamps[group] = group.lastModified()
                used -= bytes
                iterator.remove()
            }
        } catch (error: Exception) {
            reset()
            throw error
        }
    }
}

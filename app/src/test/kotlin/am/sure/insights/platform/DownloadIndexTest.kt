package am.sure.insights.platform

import java.io.File
import java.nio.file.Files
import kotlin.test.*

class DownloadIndexTest {
    private val directory = Files.createTempDirectory("sure-index").toFile()
    private val index = DownloadIndex(directory, maxFiles = 3, maxBytes = 12)

    @AfterTest fun cleanup() { directory.deleteRecursively() }

    private fun write(name: String, size: Int = 3, target: DownloadIndex = index): File {
        val file = File(directory, name)
        target.replace(file, size.toLong()) {
            checkNotNull(file.parentFile).mkdirs()
            file.writeBytes(ByteArray(size))
        }
        return file
    }

    @Test fun overwriteBecomesNewestAndLimitsAreSharedAcrossGroups() {
        val a = write("accounts/a")
        val b = write("transactions/b")
        val c = write("transactions/c")
        write("accounts/a")
        val d = write("budget/d")
        assertFalse(b.exists())
        assertTrue(a.exists() && c.exists() && d.exists())
        write("budget/d", size = 8)
        assertFalse(c.exists())
        assertEquals(8, d.length())
        assertTrue(a.exists())
    }

    @Test fun oversizedOrFailedRequestLeavesCompleteFilesIntact() {
        val a = write("accounts/a")
        assertFailsWith<IllegalStateException> { write("accounts/a", size = 13) }
        assertEquals(3, a.length())
        assertFailsWith<IllegalStateException> { index.replace(a, 3) { error("interrupted") } }
        val b = write("accounts/b", size = 12)
        assertTrue(b.exists())
        assertFalse(a.exists())
    }

    @Test fun restartAndDirectoryChangesRebuildTheIndex() {
        val a = write("accounts/a")
        a.setLastModified(1000000L)
        val next = DownloadIndex(directory, 2, 12)
        val b = write("budget/b", target = next)
        assertTrue(a.delete())
        val external = File(directory, "accounts/other")
        external.writeBytes(ByteArray(1))
        assertTrue(external.setLastModified(2000000L))
        assertTrue(checkNotNull(external.parentFile).setLastModified(3000000L))
        val c = write("budget/c", target = next)
        assertTrue(c.exists() && b.exists())
        assertFalse(external.exists())
    }
}

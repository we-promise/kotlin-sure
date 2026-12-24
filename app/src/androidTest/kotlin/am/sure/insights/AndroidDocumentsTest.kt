package am.sure.insights

import am.sure.core.api.Failure
import am.sure.core.api.Problem
import am.sure.insights.platform.AndroidDocuments
import android.content.*
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.RandomAccessFile

@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 29) // ContentResolver.wrap permits a non-exported in-process provider.
class AndroidDocumentsTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val uri = Uri.parse("content://fixture/document")

    private class TemporaryFile(val file: File) : ContentProvider() {
        var displayName = "test.csv"
        override fun onCreate() = true
        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor =
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.parseMode(mode))
        override fun query(
            uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?,
            sortOrder: String?,
        ): Cursor = MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME)).apply { addRow(arrayOf(displayName)) }
        override fun getType(uri: Uri): String = "text/plain"
        override fun insert(uri: Uri, values: ContentValues?): Uri? = error("Not used")
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    }

    private fun withDocument(test: suspend (AndroidDocuments, TemporaryFile) -> Unit) {
        val file = File.createTempFile("sample", ".txt", context.cacheDir)
        try {
            val provider = TemporaryFile(file)
            provider.attachInfo(context, ProviderInfo().apply { authority = "fixture"; exported = false })
            val documents = AndroidDocuments(ContentResolver.wrap(provider)) { "test-session" }
            runBlocking { test(documents, provider) }
        } finally { file.delete() }
    }

    @Test fun readsUtf8WithBomAndTruncatesOnlyTheChosenFile() = withDocument { documents, provider ->
        val csv = "Name,Amount\nCafé,1.24"
        provider.file.writeText("\uFEFF$csv")
        val read = documents.read(uri)
        assertEquals(csv, read.text)
        assertEquals("test-session", read.sessionId)
        assertEquals(csv.encodeToByteArray().size + 3, read.bytes)
        assertFalse(read.archive)
        documents.write(uri, "{}".encodeToByteArray())
        assertEquals("{}", provider.file.readText())
        provider.displayName = "export.NDJSON"
        assertTrue(documents.read(uri).archive)
    }

    @Test fun rejectsBadEncodingsUnsupportedUrisAndOversizedCsv() = withDocument { documents, provider ->
        suspend fun rejected(kind: Problem, location: Uri = uri) {
            val failure = try { documents.read(location); null } catch (error: Failure) { error.problem }
            assertEquals(kind, failure)
        }
        provider.file.writeText("Example")
        rejected(Problem.InvalidInput, Uri.fromFile(provider.file))
        provider.file.writeBytes(byteArrayOf(-61, 32))
        rejected(Problem.InvalidInput)
        provider.file.writeBytes(byteArrayOf(97, 0))
        rejected(Problem.InvalidInput)
        provider.file.writeText("  ")
        rejected(Problem.InvalidInput)
        RandomAccessFile(provider.file, "rw").use { it.setLength(10L * 1024 * 1024 + 1) }
        rejected(Problem.TooLarge)
        provider.displayName = "large.jsonl"
        RandomAccessFile(provider.file, "rw").use { it.setLength(24L * 1024 * 1024 + 1) }
        rejected(Problem.TooLarge)
    }
}

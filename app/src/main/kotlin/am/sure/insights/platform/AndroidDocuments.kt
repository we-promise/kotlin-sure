package am.sure.insights.platform

import am.sure.core.api.Failure
import am.sure.core.api.Problem
import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.ByteArrayOutputStream
import java.util.UUID

class ChosenDocument(val text: String, val bytes: Int, val archive: Boolean, val sessionId: String) {
    val skipCheck get() = archive && bytes > 10 * 1024 * 1024
}

interface DocumentAccess {
    suspend fun read(uri: Uri): ChosenDocument
    suspend fun write(uri: Uri, bytes: ByteArray)
}

/** Only document-provider URIs from an explicit picker action. No durable grants or temporary copies. */
class AndroidDocuments(
    private val resolver: ContentResolver, private val identifier: () -> String = { UUID.randomUUID().toString() },
) : DocumentAccess {
    private inline fun <T> document(uri: Uri, work: () -> T): T {
        if (uri.scheme != ContentResolver.SCHEME_CONTENT) throw Failure(Problem.InvalidInput)
        return try {
            work()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Failure) {
            throw failure
        } catch (_: java.nio.charset.CharacterCodingException) {
            throw Failure(Problem.InvalidInput)
        } catch (_: Exception) {
            throw Failure(Problem.Storage)
        }
    }

    override suspend fun read(uri: Uri) = document(uri) {
        val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }.orEmpty()
        val archive = name.substringAfterLast('.').lowercase() in setOf("jsonl", "ndjson")
        val limit = (if (archive) 24 else 10) * 1024 * 1024
        val data = ByteArrayOutputStream()
        val input = resolver.openInputStream(uri) ?: throw Failure(Problem.Storage)
        input.use {
            val buffer = ByteArray(65_536)
            while (true) {
                currentCoroutineContext().ensureActive()
                val n = it.read(buffer)
                if (n == -1) break
                if (n == 0) throw Failure(Problem.Storage)
                if (data.size() + n > limit) throw Failure(Problem.TooLarge)
                data.write(buffer, 0, n)
            }
        }
        val text = data.toByteArray().decodeToString(throwOnInvalidSequence = true).removePrefix("\uFEFF")
        if (text.isBlank() || '\u0000' in text) throw Failure(Problem.InvalidInput)
        ChosenDocument(text, data.size(), archive, identifier())
    }

    override suspend fun write(uri: Uri, bytes: ByteArray) = document(uri) {
        currentCoroutineContext().ensureActive()
        val output = resolver.openOutputStream(uri, "wt") ?: throw Failure(Problem.Storage)
        output.use { it.write(bytes) }
    }
}

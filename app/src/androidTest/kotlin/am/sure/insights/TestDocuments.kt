package am.sure.insights

import am.sure.insights.platform.ChosenDocument
import am.sure.insights.platform.DocumentAccess
import android.net.Uri
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.ActivityOptionsCompat

/** Supplies only a made-up provider URI, without starting another application. */
internal class TestDocuments : DocumentAccess, ActivityResultRegistryOwner {
    private val chosen = Uri.parse("content://fixture/import.csv")
    private val destination = Uri.parse("content://fixture/export.ndjson")
    @Volatile var cancel = false
    @Volatile var name: String? = null
    @Volatile var received: ByteArray? = null
    @Volatile var temporary: ByteArray? = null

    override val activityResultRegistry = object : ActivityResultRegistry() {
        override fun <I, O> onLaunch(
            requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?,
        ) {
            val output = when (contract) {
                is ActivityResultContracts.OpenDocument -> chosen
                is ActivityResultContracts.CreateDocument -> { name = input as String; destination }
                else -> error("Unexpected activity result")
            }
            dispatchResult(requestCode, if (cancel) null else output)
        }
    }

    override suspend fun read(uri: Uri): ChosenDocument {
        check(uri == chosen)
        val text = "Date,Description,Amount,Account\n2024-02-10,Book,-2.00,Everyday Checking"
        return ChosenDocument(text, text.encodeToByteArray().size, false, "file-session")
    }

    override suspend fun write(uri: Uri, bytes: ByteArray) {
        check(uri == destination)
        received = bytes.copyOf()
        temporary = bytes
    }
}

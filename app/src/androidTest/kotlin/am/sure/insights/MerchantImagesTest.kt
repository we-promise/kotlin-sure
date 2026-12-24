package am.sure.insights

import am.sure.core.api.Failure
import am.sure.core.api.Problem
import am.sure.core.domain.Label
import am.sure.insights.platform.MerchantImages
import android.graphics.Bitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

@RunWith(AndroidJUnit4::class)
class MerchantImagesTest {
    private val store = Label("store", "Store", logo = "https://sure.example/logo?v=1")

    private fun sample(): ByteArray {
        val bitmap = Bitmap.createBitmap(512, 256, Bitmap.Config.ARGB_8888)
        val output = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
        bitmap.recycle()
        return output.toByteArray()
    }

    @Test fun concurrentRowsShareATinyImageAndNewVersionsLoadSeparately() = runBlocking {
        val calls = AtomicInteger()
        val data = sample()
        val images = MerchantImages({ true }) { calls.incrementAndGet(); data }
        val results = List(8) { async { images.image(store) } }.awaitAll()
        val image = requireNotNull(images.cached(store))
        assertEquals(128, image.width)
        assertEquals(64, image.height)
        results.forEach { assertSame(image, it) }
        assertEquals(1, calls.get())
        val next = store.copy(logo = "https://sure.example/logo?v=2")
        assertNull(images.cached(next))
        assertNotNull(images.image(next))
        assertEquals(2, calls.get())
        images.close()
        assertNull(images.cached(store))
        assertNull(images.image(store))
        assertEquals(2, calls.get())
    }

    @Test fun aLateImageCannotRestoreArtworkAfterDisposalOrConnectionChange() = runBlocking {
        withTimeout(10_000) {
            for (disposal in listOf(true, false)) {
                val data = sample()
                val current = AtomicBoolean(true)
                val started = CompletableDeferred<Unit>()
                val resume = CompletableDeferred<Unit>()
                val images = MerchantImages(current::get) {
                    started.complete(Unit)
                    resume.await()
                    data
                }
                val result = async { images.image(store) }
                started.await()
                if (disposal) images.close() else current.set(false)
                resume.complete(Unit)
                assertNull(result.await())
                current.set(true)
                assertNull(images.cached(store))
            }
        }
    }

    @Test fun missingMalformedAndRefusedImagesLeaveRoomForALaterRecovery() = runBlocking {
        val calls = AtomicInteger()
        val images = MerchantImages({ true }) {
            when (calls.incrementAndGet()) {
                1 -> throw Failure(Problem.SignIn)
                2 -> byteArrayOf(0, 1)
                else -> sample()
            }
        }
        assertNull(images.image(store.copy(logo = null)))
        repeat(2) { assertNull(images.image(store)) }
        assertNull(images.cached(store))
        assertNotNull(images.image(store))
        assertEquals(3, calls.get())
    }
}

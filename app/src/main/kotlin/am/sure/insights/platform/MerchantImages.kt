package am.sure.insights.platform

import am.sure.core.api.Failure
import am.sure.core.domain.Label
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** Decoded thumbnails belong to one connected UI. The caller owns and cancels each load. */
class MerchantImages(
    private val current: () -> Boolean,
    private val fetch: suspend (Label) -> ByteArray?,
) {
    private data class Key(val merchant: String, val url: String)

    // Charging at least 1/256 of capacity per entry bounds the number of tiny images too.
    private val memory = object : LruCache<Key, Bitmap>(10 * 1024 * 1024) {
        override fun sizeOf(key: Key, value: Bitmap) = maxOf(40960, value.allocationByteCount)
    }
    private val permits = Semaphore(3)
    // A fixed number of locks lets repeated rows share a successful load without retaining URLs.
    private val locks = Array(32) { Mutex() }
    private var closed = false

    fun close() = synchronized(memory) {
        closed = true
        memory.evictAll()
    }

    fun cached(merchant: Label): Bitmap? = synchronized(memory) {
        if (closed || !current()) null else merchant.logo?.let { memory.get(Key(merchant.id, it)) }
    }

    suspend fun image(merchant: Label): Bitmap? = withContext(Dispatchers.IO) {
        val key = Key(merchant.id, merchant.logo ?: return@withContext null)
        locks[key.hashCode().and(Int.MAX_VALUE) % locks.size].withLock {
            cached(merchant)?.let { return@withLock it }
            permits.withPermit {
                if (synchronized(memory) { closed || !current() }) return@withPermit null
                val bytes = try { fetch(merchant) } catch (_: Failure) { null } ?: return@withPermit null
                currentCoroutineContext().ensureActive()
                val bitmap = thumbnail(bytes) ?: return@withPermit null
                currentCoroutineContext().ensureActive()
                synchronized(memory) {
                    if (closed || !current()) null
                    else bitmap.also { memory.put(key, it) }
                }
            }
        }
    }

    private fun thumbnail(bytes: ByteArray): Bitmap? {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        if (options.outWidth !in 1..8192 || options.outHeight !in 1..8192) return null
        options.inJustDecodeBounds = false
        options.inSampleSize = 1
        val largestSide = maxOf(options.outWidth, options.outHeight)
        while (largestSide > 128 * options.inSampleSize) options.inSampleSize *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    }
}

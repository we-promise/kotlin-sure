package am.sure.insights.platform

import am.sure.core.api.Failure
import am.sure.core.api.Transactions
import am.sure.core.domain.Label
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

class MerchantImages(private val transactions: Transactions) {
    private val memory = object : LruCache<String, Bitmap>(10 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = maxOf(40960, value.byteCount)
    }
    private val permits = Semaphore(3)
    fun cached(merchant: Label) = merchant.logo?.let { memory.get(merchant.id + it) }

    suspend fun image(merchant: Label): Bitmap? = withContext(Dispatchers.IO) {
        val url = merchant.logo ?: return@withContext null
        permits.withPermit {
            cached(merchant)?.let { return@withPermit it }
            val bytes = try { transactions.logo(merchant) } catch (_: Failure) { null } ?: return@withPermit null
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            if (options.outWidth !in 1..8192 || options.outHeight !in 1..8192) return@withPermit null
            options.inJustDecodeBounds = false
            options.inSampleSize = 1
            while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize > 256) options.inSampleSize *= 2
            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: return@withPermit null
            currentCoroutineContext().ensureActive()
            memory.put(merchant.id + url, bitmap)
            bitmap
        }
    }
}

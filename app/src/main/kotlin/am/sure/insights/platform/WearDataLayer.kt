package am.sure.insights.platform

import am.sure.core.session.WatchTransport
import am.sure.wearlink.FeedCodec
import android.content.Context
import com.google.android.gms.wearable.PutDataRequest
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

class WearDataLayer(private val context: Context) : WatchTransport {
    override suspend fun replace(payload: ByteArray) = try {
        withTimeoutOrNull(6_000) {
            val request = PutDataRequest.create(FeedCodec.path).setData(payload).setUrgent()
            Wearable.getDataClient(context).putDataItem(request).await()
            true
        } == true
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        false
    }
}

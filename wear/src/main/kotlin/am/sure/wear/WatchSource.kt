package am.sure.wear

import am.sure.wearlink.FeedCodec
import am.sure.wearlink.FeedReceiver
import am.sure.wearlink.InsightFeed
import android.content.Context
import androidx.core.net.toUri
import com.google.android.gms.wearable.DataClient
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

sealed interface WatchState {
    data object Opening : WatchState
    data object Disabled : WatchState
    data object Unavailable : WatchState
    data class Active(val feed: InsightFeed) : WatchState
}

fun interface WatchSource {
    fun states(): Flow<WatchState>
}

/** One authoritative Data Item is the offline copy. The app writes no second cache on the watch. */
class WatchDataLayer(private val context: Context) : WatchSource {
    private val uri = "wear://*${FeedCodec.path}".toUri()
    private val receiver = FeedReceiver()

    override fun states(): Flow<WatchState> = flow {
        val client = Wearable.getDataClient(context)
        val notifications = callbackFlow {
            val listener = DataClient.OnDataChangedListener { trySend(Unit) }
            try {
                client.addListener(listener, uri, DataClient.FILTER_LITERAL).await()
                trySend(Unit)
                awaitClose()
            } finally {
                client.removeListener(listener)
            }
        }
        emitAll(notifications.conflate().map { read(client) })
    }.catch { error ->
        if (error is CancellationException) throw error
        emit(WatchState.Unavailable)
    }.flowOn(Dispatchers.IO)

    private suspend fun read(client: DataClient): WatchState {
        val items = withTimeoutOrNull(8_000) { client.getDataItems(uri, DataClient.FILTER_LITERAL).await() }
            ?: return WatchState.Unavailable
        val payload = try {
            if (items.count == 0) return WatchState.Disabled
            if (items.count != 1) return WatchState.Unavailable
            items.get(0).data?.copyOf() ?: return WatchState.Disabled
        } finally {
            items.release()
        }
        val feed = receiver.accept(payload) ?: return WatchState.Unavailable
        return if (feed.sharing) WatchState.Active(feed) else WatchState.Disabled
    }
}

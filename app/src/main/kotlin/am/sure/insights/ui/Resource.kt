package am.sure.insights.ui

import am.sure.core.api.Failure
import am.sure.core.api.Problem
import am.sure.core.session.Read
import androidx.compose.runtime.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Only the newest read for this view may publish. Edits also invalidate in-flight reads. */
class Resource<T> {
    var data by mutableStateOf<Read<T>?>(null)
        private set
    val value get() = data?.value
    var loading by mutableStateOf(false)
        private set
    var failure by mutableStateOf<Problem?>(null)
        private set
    private var generation = 0
    private var reported = -1

    /** An error shown on two different surfaces still represents a single failed request. */
    fun visibleFailure(): Problem? {
        val error = failure ?: return null
        if (data != null || loading || generation == reported) return null
        reported = generation
        return error
    }
    var preview by mutableStateOf(false)
        private set

    fun seed(value: Read<T>) {
        if (data == null && !loading && failure == null) {
            data = value
            preview = true
        }
    }

    fun clear() {
        generation++
        data = null
        preview = false
        loading = false
        failure = null
    }

    fun copyFrom(other: Resource<T>) {
        generation++
        data = other.data
        preview = other.preview
        loading = false
        failure = other.failure
    }

    fun modify(change: (T) -> T) {
        generation++
        loading = false
        data = data?.let { it.copy(value = change(it.value)) }
    }

    suspend fun fetch(request: suspend () -> Read<T>) {
        val ticket = ++generation
        loading = true
        failure = null
        try {
            val result = withContext(Dispatchers.IO) { request() }
            if (generation == ticket) {
                data = result
                preview = false
            }
        } catch (error: Failure) {
            if (generation == ticket) {
                if (preview && !error.problem.permitsOfflineRead) data = null
                preview = false
                failure = error.problem
            }
        } finally {
            if (generation == ticket) loading = false
        }
    }
}

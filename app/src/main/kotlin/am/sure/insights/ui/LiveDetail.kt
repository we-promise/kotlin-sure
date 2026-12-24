package am.sure.insights.ui

import am.sure.core.session.Read
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember

/** Live detail lists can keep an acknowledged change while refreshing. They are never persisted.
 * A different account or date window always starts with a new resource. */
@Composable
internal fun <T> SureModel.liveDetail(vararg keys: Any?, fetch: suspend () -> T): Resource<T> {
    val resource = remember(*keys) { Resource<T>() }
    DisposableEffect(resource) {
        visibleDetails.add(resource)
        onDispose { visibleDetails.remove(resource) }
    }
    LaunchedEffect(resource, refreshId) {
        resource.fetch { Read(fetch(), clock.instant()) }
    }
    return resource
}

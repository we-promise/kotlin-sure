package am.sure.insights.ui

import am.sure.core.api.Failure
import am.sure.core.api.Problem
import am.sure.core.session.Read
import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import java.time.Instant
import kotlin.test.*

class ResourceTest {
    @Test fun aVisibleFailureIsReportedOnlyOnceAndNeverWithRetainedData() = runTest {
        val resource = Resource<Int>()
        resource.fetch { throw Failure(Problem.Timeout) }
        assertEquals(Problem.Timeout, resource.visibleFailure())
        assertNull(resource.visibleFailure())
        resource.fetch { throw Failure(Problem.Timeout) }
        assertEquals(Problem.Timeout, resource.visibleFailure())
        resource.fetch { Read(2, first, Problem.Offline) }
        assertNull(resource.visibleFailure())
        resource.fetch { throw Failure(Problem.Server) }
        assertNull(resource.visibleFailure())
    }

    private val first = Instant.parse("2026-08-15T08:00:00Z")
    private val last = first.plusSeconds(90)

    @Test fun staleCompletionCannotOverwriteANewerEditOrClear() = runTest {
        val resource = Resource<String>()
        resource.fetch { Read("old", first) }
        val started = CompletableDeferred<Unit>()
        val result = CompletableDeferred<Read<String>>()
        val request = launch { resource.fetch { started.complete(Unit); result.await() } }
        started.await()
        resource.modify { "edited" }
        result.complete(Read("stale", last))
        request.join()
        assertEquals("edited", resource.value)
        assertFalse(resource.loading)
        resource.clear()
        assertNull(resource.value)
    }

    @Test fun offlineUsesOldestAffectedDownloadAndAuthTakesPriority() = runTest {
        val older = Resource<Int>()
        val newer = Resource<Int>()
        val healthy = Resource<Int>()
        older.fetch { Read(1, first, Problem.Timeout) }
        newer.fetch { Read(2, last, Problem.Offline) }
        healthy.fetch { Read(3, first.minusSeconds(180)) }
        val all = listOf(older, newer, healthy)
        assertEquals(Freshness.Offline, syncReport(all).status)
        assertEquals(first, syncReport(all).since)
        newer.fetch { Read(2, last, Problem.Paused) }
        assertEquals(Freshness.Paused, syncReport(all).status)
        older.fetch { throw Failure(Problem.SignIn) }
        assertEquals(Freshness.SignIn, syncReport(all).status)
        assertNull(syncReport(all).since)
        older.fetch { Read(3, last) }
        newer.fetch { Read(4, last) }
        assertEquals(Freshness.Current, syncReport(all).status)
    }

    @Test fun aPreviewIsNotAResponseToAnInvalidOrForbiddenRead() = runTest {
        for (problem in listOf(Problem.Scope, Problem.SignIn, Problem.Malformed, Problem.Server)) {
            val resource = Resource<Int>()
            resource.seed(Read(3, first))
            assertEquals(SyncReport(Freshness.Downloaded, first), syncReport(listOf(resource)))
            resource.fetch { throw Failure(problem) }
            assertNull(resource.data)
            assertEquals(problem, resource.failure)
            assertFalse(resource.preview)
        }
    }

    @Test fun whenThereIsNoDataTheFailureBelongsInThePage() = runTest {
        val resource = Resource<Int>()
        resource.fetch { throw Failure(Problem.Offline) }
        assertEquals(Freshness.Current, syncReport(listOf(resource)).status)
        assertEquals(Problem.Offline, resource.failure)
    }
}

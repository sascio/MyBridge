// The coroutines-test surface these tests use, for scripts/kotlin-test.sh only.
package kotlinx.coroutines.test

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.startCoroutine

/**
 * Runs a suspending test body to completion.
 *
 * The real runTest owns a whole virtual-time scheduler; these tests do no real suspension, so
 * driving the continuation until it finishes is equivalent for them. If a body ever does suspend
 * on something that never resumes, this returns early rather than hanging - and the test then
 * fails on its assertion instead of the suite stalling.
 */
@ExperimentalCoroutinesApi
fun runTest(block: suspend () -> Unit) {
    var done = false
    var failure: Throwable? = null
    block.startCoroutine(
        object : Continuation<Unit> {
            override val context = EmptyCoroutineContext
            override fun resumeWith(result: Result<Unit>) {
                done = true
                result.exceptionOrNull()?.let { failure = it }
            }
        },
    )
    if (!done) throw UnsupportedOperationException("test body suspended on a real dispatcher")
    failure?.let { throw it }
}

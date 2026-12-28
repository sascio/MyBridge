// Minimal coroutines surface, for scripts/kotlin-compile.sh only.
//
// The real kotlinx-coroutines jar cannot be fetched from this sandbox (pypi has no JVM build and
// the npm package is the JS one). These declarations are enough for the compiler to resolve the
// port's own code so that its real errors - a wrong type, a missed argument, an unclosed
// declaration - are what get reported, instead of thirty "unresolved reference: coroutines".
//
// Nothing here is shipped: the directory is outside every source set.
package kotlinx.coroutines

import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.startCoroutine
import kotlin.coroutines.EmptyCoroutineContext

open class CancellationException(message: String? = null) : IllegalStateException(message)

object Dispatchers {
    val Default: CoroutineContext = EmptyCoroutineContext
    val IO: CoroutineContext = EmptyCoroutineContext
    val Main: CoroutineContext = EmptyCoroutineContext
    val Unconfined: CoroutineContext = EmptyCoroutineContext
}

annotation class ExperimentalCoroutinesApi

suspend fun currentCoroutineContext(): CoroutineContext = EmptyCoroutineContext

fun CoroutineContext.ensureActive() {}

suspend fun <T> withContext(context: CoroutineContext, block: suspend () -> T): T = block()

suspend fun <T> coroutineScope(block: suspend () -> T): T = block()

suspend fun <T> async(block: suspend () -> T): T = block()

suspend fun <T> List<T>.awaitAll(): List<T> = this

/** Drives a suspending block to completion on the calling thread. */
fun <T> runBlocking(block: suspend () -> T): T {
    var result: T? = null
    var failure: Throwable? = null
    block.startCoroutine(
        object : kotlin.coroutines.Continuation<T> {
            override val context = EmptyCoroutineContext
            override fun resumeWith(outcome: Result<T>) {
                outcome.exceptionOrNull()?.let { failure = it }
                result = outcome.getOrNull()
            }
        },
    )
    failure?.let { throw it }
    @Suppress("UNCHECKED_CAST")
    return result as T
}

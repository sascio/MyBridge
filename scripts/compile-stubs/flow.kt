// Minimal flow surface, for scripts/kotlin-compile.sh only. See coroutines.kt.
package kotlinx.coroutines.flow

import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.startCoroutine

interface Flow<out T> {
    suspend fun collect(collector: FlowCollector<T>)
}

interface FlowCollector<in T> {
    suspend fun emit(value: T)
}

interface StateFlow<out T> : Flow<T> {
    val value: T
}

interface MutableStateFlow<T> : StateFlow<T> {
    override var value: T
}

fun <T> MutableStateFlow(value: T): MutableStateFlow<T> = MutableStateFlowImpl(value)

fun <T> MutableStateFlow(value: T, unused: Unit = Unit): MutableStateFlow<T> = MutableStateFlowImpl(value)

class MutableStateFlowImpl<T>(initial: T) : MutableStateFlow<T> {
    override var value: T = initial
    override suspend fun collect(collector: FlowCollector<T>) {
        collector.emit(value)
    }
}

fun <T> MutableStateFlow<T>.asStateFlow(): StateFlow<T> = this

fun <T> flow(block: suspend FlowCollector<T>.() -> Unit): Flow<T> = object : Flow<T> {
    override suspend fun collect(collector: FlowCollector<T>) {
        block(collector)
    }
}

suspend fun <T> FlowCollector<T>.emitAll(other: Flow<T>) {
    other.collect(this)
}

fun <T, R> Flow<T>.mapLatest(transform: suspend (T) -> R): Flow<R> = flow {
    // Sequential rather than "latest wins": with no dispatcher here nothing overlaps, so taking
    // every value is the same result and does not need a cancellation scheme.
    val upstream = this@mapLatest
    upstream.collect(object : FlowCollector<T> {
        override suspend fun emit(value: T) {
            this@flow.emit(transform(value))
        }
    })
}

fun <T> Flow<T>.flowOn(context: CoroutineContext): Flow<T> = this

fun <T> Flow<T>.buffer(capacity: Int = 64): Flow<T> = this

fun <T> flowOf(value: T): Flow<T> = flow { emit(value) }

fun <T> flowOf(vararg values: T): Flow<T> = flow { for (v in values) emit(v) }

fun <T> Flow<T>.toList(): List<T> {
    val out = ArrayList<T>()
    val upstream = this
    kotlinx.coroutines.runBlocking {
        upstream.collect(object : FlowCollector<T> {
            override suspend fun emit(value: T) {
                out += value
            }
        })
    }
    return out
}

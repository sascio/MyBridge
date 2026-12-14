// Minimal flow surface, for scripts/kotlin-compile.sh only. See coroutines.kt.
package kotlinx.coroutines.flow

import kotlin.coroutines.CoroutineContext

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
        collector.block()
    }
}

suspend fun <T> FlowCollector<T>.emitAll(other: Flow<T>) {}

fun <T, R> Flow<T>.mapLatest(transform: suspend (T) -> R): Flow<R> = this as Flow<R>

fun <T> Flow<T>.flowOn(context: CoroutineContext): Flow<T> = this

fun <T> Flow<T>.buffer(capacity: Int = 64): Flow<T> = this

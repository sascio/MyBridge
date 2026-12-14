package kotlinx.atomicfu.locks

// The lightweight JVM-only test harness substitutes the real multiplatform dependency.
class SynchronizedObject
inline fun <T> synchronized(lock: SynchronizedObject, block: () -> T): T =
    kotlin.synchronized(lock, block)

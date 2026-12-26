// The kotlin.test surface these tests use, for scripts/kotlin-test.sh only.
//
// The real kotlin-test jar is on Maven Central, which is not reachable here. These are the same
// assertions with the same messages, backed by a runner in the same directory that reflects over
// the compiled test classes.
package kotlin.test

@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
annotation class Test

@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
annotation class BeforeTest

/** A test that does not apply here (a platform it needs, a feature it lacks). */
class IgnoredTestException(message: String) : RuntimeException(message)

class AssertionFailedError(message: String) : AssertionError(message)

fun fail(message: String? = null): Nothing = throw AssertionFailedError(message ?: "failed")

fun assertTrue(actual: Boolean, message: String? = null) {
    if (!actual) throw AssertionFailedError(message ?: "expected true, was false")
}

fun assertFalse(actual: Boolean, message: String? = null) {
    if (actual) throw AssertionFailedError(message ?: "expected false, was true")
}

fun <T> assertEquals(expected: T, actual: T, message: String? = null) {
    if (expected != actual) {
        throw AssertionFailedError(
            (message?.plus(": ") ?: "") + "expected <$expected>, actual <$actual>",
        )
    }
}

fun assertEquals(expected: Double, actual: Double, absoluteTolerance: Double, message: String? = null) {
    if (kotlin.math.abs(expected - actual) > absoluteTolerance) {
        throw AssertionFailedError(
            (message?.plus(": ") ?: "") + "expected <$expected> +/- $absoluteTolerance, actual <$actual>",
        )
    }
}

@OptIn(kotlin.contracts.ExperimentalContracts::class)
fun <T : Any> assertNotNull(actual: T?, message: String? = null): T {
    // The contract is what lets a test write `val x = assertNotNull(y)` and then use x, exactly as
    // kotlin.test's own assertion does; without it every test here fails to compile.
    kotlin.contracts.contract { returns() implies (actual != null) }
    return actual ?: throw AssertionFailedError(message ?: "expected a value, was null")
}

fun <T> assertNull(actual: T?, message: String? = null) {
    if (actual != null) throw AssertionFailedError((message?.plus(": ") ?: "") + "expected null, was <$actual>")
}

fun <T> assertSame(expected: T, actual: T, message: String? = null) {
    if (expected !== actual) throw AssertionFailedError((message?.plus(": ") ?: "") + "expected the same instance")
}

inline fun <reified T : Throwable> assertFailsWith(message: String? = null, block: () -> Unit): T {
    try {
        block()
    } catch (error: Throwable) {
        if (error is T) return error
        throw AssertionFailedError((message?.plus(": ") ?: "") + "expected ${T::class.simpleName}, got ${error::class.simpleName}")
    }
    throw AssertionFailedError((message?.plus(": ") ?: "") + "expected ${T::class.simpleName}, nothing was thrown")
}

@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
annotation class AfterTest

// Minimal kotlinx-datetime surface, for scripts/kotlin-compile.sh only. See coroutines.kt.
//
// Only what the Live TV sources name. It is not a calendar implementation and must never be used
// for behaviour: it exists so the compiler can resolve the port's own code.
package kotlinx.datetime

class LocalDate(val year: Int, val monthNumber: Int, val dayOfMonth: Int) {
    val month: Int get() = monthNumber
    val day: Int get() = dayOfMonth
}

class LocalDateTime(val date: LocalDate, val hour: Int, val minute: Int, val second: Int, val nanosecond: Int)

class LocalTime(val hour: Int, val minute: Int, val second: Int, val nanosecond: Int)

class TimeZone(val id: String) {
    companion object {
        val UTC: TimeZone = TimeZone("UTC")
        val currentSystemDefault: TimeZone get() = TimeZone("local")
    }
}

class Instant(val epochMilliseconds: Long = 0) : Comparable<Instant> {
    override fun compareTo(other: Instant): Int = epochMilliseconds.compareTo(other.epochMilliseconds)

    companion object {
        fun fromEpochMilliseconds(epochMilliseconds: Long): Instant = Instant(epochMilliseconds)
        fun fromEpochSeconds(epochSeconds: Long): Instant = Instant(epochSeconds * 1000)
    }
}

fun Instant.toLocalDateTime(timeZone: TimeZone): LocalDateTime =
    LocalDateTime(LocalDate(1970, 1, 1), 0, 0, 0, 0)

fun LocalDateTime.toInstant(timeZone: TimeZone): Instant = Instant(0)

fun LocalDate.atStartOfDayIn(timeZone: TimeZone): Instant = Instant(0)

interface Clock {
    fun now(): Instant

    companion object {
        val System: Clock = object : Clock {
            override fun now(): Instant = Instant.fromEpochMilliseconds(0)
        }
    }
}

val Instant.Companion.System: Clock get() = Clock.System

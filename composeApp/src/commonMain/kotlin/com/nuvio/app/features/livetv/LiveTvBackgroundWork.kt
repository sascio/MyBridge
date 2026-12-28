package com.nuvio.app.features.livetv

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first

/**
 * Holds optional Live TV background work while the player is on screen.
 *
 * Downloading and parsing a playlist or a guide file is expensive, and on a modest device
 * it competes with the video for the processor, the network and the storage. The symptom
 * is not an error but a stutter in the film the viewer is actually watching - the work
 * they did not ask for interrupting the thing they did.
 *
 * So optional work waits. Work that was requested explicitly (the viewer tapped
 * "Update now") does not, because they are already waiting for it and would read the
 * delay as a hang.
 *
 * This is a gate, not a scheduler: it does not slow anything down, it only defers what
 * nobody is waiting for until nobody is watching.
 */
internal object LiveTvBackgroundWork {

    private val playing = MutableStateFlow(false)

    /** Whether the player is currently on screen. Read by the repository before deferring. */
    val isPlayerOpen: Boolean get() = playing.value

    /**
     * Records whether the player is open.
     *
     * Called from navigation, so it has to be cheap and non-throwing: a mistake here shows
     * up as work that never resumes, so it must not depend on anything that can fail.
     */
    fun setPlayerOpen(open: Boolean) {
        playing.value = open
    }

    /**
     * Suspends until the player closes. Returns immediately when it is already closed.
     *
     * `first { !it }` re-reads the current value before suspending, so there is no window in
     * which the player closes between the check and the wait and the caller sleeps through
     * it - a lost wakeup here would mean work that never resumes.
     */
    suspend fun awaitPlayerIdle() {
        playing.first { !it }
    }

    /**
     * Runs [block] as optional work, deferring it until the player closes.
     *
     * The block is re-run from the start if the player opens while it is executing -
     * because a half-finished parse published as complete is worse than one that never
     * ran. [block] therefore has to be safe to repeat, and must publish its result only
     * once it has finished.
     *
     * Cancellation is honoured between attempts and inside them via
     * [ensureActive], so cancelling a load does not leave it looping.
     */
    suspend fun <T> optional(block: suspend () -> T): T {
        while (true) {
            awaitPlayerIdle()
            currentCoroutineContext().ensureActive()
            if (!playing.value) {
                val result = block()
                // The player can open *during* the block. Discard the result rather than
                // publish work that overlapped playback, and start again afterwards.
                if (!playing.value) return result
            }
        }
    }
}

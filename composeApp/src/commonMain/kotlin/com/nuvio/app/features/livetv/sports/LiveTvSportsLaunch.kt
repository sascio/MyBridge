package com.nuvio.app.features.livetv.sports

/**
 * Where the Sports screens are asked to open, ported from the reference `SportsLaunch` and
 * `SportsWatchLaunch`.
 *
 * In the reference these are plain objects holding @Volatile fields, because a navigation
 * request has to survive a recomposition but must never be part of saved state: a channel key in
 * a route would put a playlist's credentials in the URL, and a restored route would reopen a
 * screen the viewer had already left. Both properties are preserved here.
 */
object LiveTvSportsLaunch {

    private var openPicker = false
    private var openArrange = false
    private var pendingEvent: String? = null
    private val _eventRevision = kotlinx.coroutines.flow.MutableStateFlow(0L)
    val eventRevision: kotlinx.coroutines.flow.StateFlow<Long> = _eventRevision
    private var openFrom: Origin? = null

    /** Where a game was opened from (a page's route and its name), for Back on the game page. */
    data class Origin(val route: String, val label: String)

    /** A replay from the start, for Live TV to start when it opens. */
    data class Catchup(val channelKey: String, val program: com.nuvio.app.features.livetv.LiveTvEpgProgram)

    /**
     * Live TV was opened from the Sports page (Back goes back there), and on which game.
     *
     * [returnSetAt] exists for one reason: Live TV's screens are swapped in once on the way, so a
     * "drop" arriving within five seconds of the handoff is the opening, not the viewer leaving.
     * Without it, Back stops going to Sports on the very first trip.
     */
    private var returnTo: String? = null
    private var focusEvent: String? = null
    private var returnSetAt = 0L

    private var catchup: Catchup? = null

    fun openedFromSports(eventId: String) {
        returnTo = eventId
        focusEvent = eventId
        returnSetAt = kotlin.time.Clock.System.now().toEpochMilliseconds()
    }

    /** Live TV was opened from Sports without a game (a network channel): Back still goes to Sports. */
    fun openedFromSports() {
        returnTo = ""
        focusEvent = null
        returnSetAt = kotlin.time.Clock.System.now().toEpochMilliseconds()
    }

    fun takeReturnToSports(): Boolean = (returnTo != null).also { returnTo = null }

    val isWatchingFromSports: Boolean
        get() = returnTo != null

    val watchingEventId: String?
        get() = returnTo?.takeIf { it.isNotBlank() }

    fun clearReturn() {
        returnTo = null
        focusEvent = null
    }

    /** Live TV closed some other way: Back there no longer goes to Sports. */
    fun dropReturn() {
        val now = kotlin.time.Clock.System.now().toEpochMilliseconds()
        // Not while Live TV is still opening (its screens are swapped in once on the way).
        if (now - returnSetAt > 5_000) returnTo = null
    }

    fun takeFocusEvent(): String? = focusEvent.also { focusEvent = null }

    fun catchup(c: Catchup) {
        catchup = c
    }

    fun takeCatchup(): Catchup? = catchup.also { catchup = null }

    fun openPicker() {
        openPicker = true
    }

    /** Open Follow Teams & Leagues straight on Arrange My Sports (from Sports settings). */
    fun openArrange() {
        openArrange = true
        openPicker = true
    }

    fun takeOpenArrange(): Boolean = openArrange.also { openArrange = false }

    fun takeOpenPicker(): Boolean = openPicker.also { openPicker = false }

    /** Open a game. [from]: the page it was opened from; Back on the game goes back there. */
    fun openEvent(id: String, from: Origin? = null) {
        pendingEvent = id
        openFrom = from
        _eventRevision.value += 1
    }

    fun takeOpenEvent(): String? = pendingEvent.also { pendingEvent = null }

    fun takeOpenFrom(): Origin? = openFrom.also { openFrom = null }
}

/**
 * The handoff into the player, ported from the reference `SportsWatchLaunch`.
 *
 * A single pane and a multi-pane watch are different arrivals, and the channel key stays in
 * memory rather than in the navigation route so a playlist's credentials never end up in a URL
 * or in saved state that a restore could replay.
 */
object LiveTvSportsWatchLaunch {

    data class Request(val panes: Int, val channelKey: String?, val eventId: String? = null)

    data class SingleSelection(val channelKey: String, val eventId: String?)

    data class SingleHandoff(
        val id: Long,
        val profileId: Int,
        val channelKey: String,
        val eventId: String?,
    )

    private var pending: Request? = null
    private var singleSelection: SingleSelection? = null
    private var preparedEvent: Pair<String?, String?>? = null
    private var nextHandoffId = 0L

    private val _singleHandoff = kotlinx.coroutines.flow.MutableStateFlow<SingleHandoff?>(null)
    val singleHandoff: kotlinx.coroutines.flow.StateFlow<SingleHandoff?> = _singleHandoff

    private val _openSingleStrip = kotlinx.coroutines.flow.MutableStateFlow(false)
    val openSingleStrip: kotlinx.coroutines.flow.StateFlow<Boolean> = _openSingleStrip

    /**
     * Ask for a watch, in [panes] panes (clamped to one to four).
     *
     * A prepared event is consumed here, and only used when it was prepared for this very
     * channel — otherwise a stale preparation from a previous game would open the wrong event.
     */
    fun request(panes: Int, channelKey: String?) {
        _singleHandoff.value?.let(::cancelSingleHandoff)
        singleStripOpened()
        val prepared = preparedEvent.also { preparedEvent = null }
        val eventId = if (prepared != null) {
            prepared.second.takeIf { prepared.first == channelKey }
        } else {
            LiveTvSportsLaunch.watchingEventId
        }
        pending = Request(panes.coerceIn(1, 4), channelKey, eventId)
    }

    fun take(): Request = (pending ?: Request(2, null)).also { pending = null }

    fun prepareEvent(channelKey: String?, eventId: String?) {
        preparedEvent = channelKey to eventId
    }

    /** Called only after releasing the outgoing pane session. The arrived guide owns playback. */
    fun returnToSingle(profileId: Int, channelKey: String, eventId: String?) {
        singleStripOpened()
        nextHandoffId += 1
        _singleHandoff.value = SingleHandoff(nextHandoffId, profileId, channelKey, eventId)
    }

    /**
     * Completes a handoff. False when it is stale (the viewer has moved on) or was prepared for
     * another profile — switching profiles mid-handoff must not start the other profile's
     * channel.
     */
    fun finishSingleHandoff(handoff: SingleHandoff, currentProfile: Int): Boolean {
        if (_singleHandoff.value != handoff) return false
        _singleHandoff.value = null
        if (handoff.profileId != currentProfile) return false
        singleSelection = SingleSelection(handoff.channelKey, handoff.eventId)
        _openSingleStrip.value = true
        return true
    }

    fun cancelSingleHandoff(handoff: SingleHandoff) {
        if (_singleHandoff.value == handoff) {
            _singleHandoff.value = null
            singleStripOpened()
        }
    }

    fun peekSingleSelection(): SingleSelection? = singleSelection

    fun takeSingleSelection(): SingleSelection? = singleSelection.also { singleSelection = null }

    fun singleStripOpened() {
        singleSelection = null
        _openSingleStrip.value = false
    }
}

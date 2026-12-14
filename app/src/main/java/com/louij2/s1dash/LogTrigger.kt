package com.louij2.s1dash

/**
 * When to record on its own (#1038, #1300): on any pull over 70 % pedal (WOT), the whole time a chosen
 * map slot is running, or both. The cruise signal isn't used any more: with a map-switch patch the stalk
 * is the map menu, so "cruise" fired on map changes (12-13 drive). Old "cruise" / "either" settings now
 * mean WOT.
 *
 * Pulls close together become one log: after the trigger ends the recording keeps a [tailMs] tail, and
 * if it fires again within [joinMs] the gap is kept too, so a run of pulls isn't cut into fragments.
 * The 2 s lead-in comes from the rows the auto recorder keeps in memory.
 */
class LogTrigger(mode: String, private val slot: Int? = null,
                 private val tailMs: Long = TAIL_MS, private val joinMs: Long = JOIN_MS) {
    enum class State { IDLE, ON, GAP }

    val mode: String = when (mode) { "cruise", "either" -> "pedal"; else -> mode }
    private var lastFired = -1L

    /** What started the current recording: "WOT" or "MAP 2" (the blue dot's label). */
    var cause = ""
        private set

    val armed get() = mode == "pedal" || (mode in setOf("slot", "both") && slot != null)

    /** Which condition fires now, null if none: WOT wins when both do. */
    fun why(pedal: Double?, slotNow: Int?): String? {
        val p = mode != "slot" && (pedal ?: 0.0) > PEDAL_ABOVE
        val s = mode != "pedal" && slot != null && slotNow == slot
        return if (p) "WOT" else if (s) "MAP $slot" else null
    }

    fun fires(pedal: Double?, slotNow: Int?) = why(pedal, slotNow) != null

    /**
     * ON while firing or in the tail; GAP after the tail while a new pull would still join the same log
     * (the recorder holds those rows back and keeps them only if it fires again); IDLE otherwise.
     */
    fun update(nowMs: Long, pedal: Double?, slotNow: Int?): State {
        val w = why(pedal, slotNow)
        if (w != null) { if (lastFired < 0 || nowMs - lastFired > joinMs) cause = w; lastFired = nowMs }
        if (lastFired < 0) return State.IDLE
        val since = nowMs - lastFired
        return if (since <= tailMs) State.ON else if (since <= joinMs) State.GAP else State.IDLE
    }

    companion object {
        val MODES = setOf("pedal", "slot", "both")
        const val PEDAL_ABOVE = 70.0
        const val LEAD_MS = 2000L
        const val TAIL_MS = 5000L
        const val JOIN_MS = 10000L
        /** Read every cycle while armed, so a pull starts the recording straight away. */
        val KEYS = setOf("pedal")
    }
}

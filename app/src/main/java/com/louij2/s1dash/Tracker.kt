package com.louij2.s1dash

import kotlin.math.max

/**
 * "Track the car" (#1263): what to send to our own s1-logs server, decided once a second from the
 * engine state, the newest GPS fix and whether there's internet. Free of Android, so it's unit-tested.
 *
 * - Engine running: a position every [POINT_MS] (ignition = true).
 * - Engine starts: ignition_on. At the first fix after that, moved_while_off if the car is more than
 *   max(150 m, 2 x accuracy) from where it was left.
 * - Engine stopped for [OFF_MS]: ignition_off and parked (the spot). The Tbox usually loses power with
 *   the ignition first; then parked is sent at the next start, stamped with the last fix's time.
 * - GPS gone for [LOST_MS] with the engine running: gps_lost. GPS and internet gone together:
 *   jamming_suspected (it arrives once the internet is back; the server notices the silence first).
 * - Still powered with the engine off (does the Tbox stay on when locked?): a heartbeat every
 *   [HEARTBEAT_MS]; the first says so, so the first build tells us which case the car is.
 */
class TrackPlan(saved: Saved? = null) {
    data class Spot(val t: Long, val lat: Double, val lon: Double, val acc: Double?)
    /** What survives a power cut: the last spot, and whether the engine was running then. */
    data class Saved(val spot: Spot?, val running: Boolean)
    data class Row(val t: Long, val lat: Double?, val lon: Double?, val acc: Double? = null, val kmh: Double? = null,
                   val heading: Double? = null, val ignition: Boolean?, val event: String? = null,
                   val extra: Map<String, Any> = emptyMap(), val volts: Double? = null)

    private var spot: Spot? = saved?.spot
    private var running = false
    private var stoppedSince: Long? = null
    private var lastPoint = Long.MIN_VALUE / 2
    private var moveFrom: Spot? = saved?.spot          // checked at the first fix after a start
    private var lateParked: Spot? = saved?.spot?.takeIf { saved.running }
    private var fixSince: Long? = null                 // the last fresh fix, for gps_lost
    private var gpsLostSent = false
    private var offlineSince: Long? = null
    private var jamSent = false
    private var lastHeartbeat: Long? = null
    private var heartbeats = 0                     // in a row with the engine off: 1 = still powered after 5 min

    fun saved() = Saved(spot, running)

    private fun at(t: Long, event: String?, ignition: Boolean?, extra: Map<String, Any> = emptyMap()) =
        Row(t, spot?.lat, spot?.lon, spot?.acc, ignition = ignition, event = event, extra = extra)

    fun tick(now: Long, engine: Boolean, fix: Geo.Fix?, online: Boolean): List<Row> {
        val out = ArrayList<Row>()
        lateParked?.let { out.add(Row(it.t, it.lat, it.lon, it.acc, ignition = false, event = "parked", extra = mapOf("late" to true))); lateParked = null }
        val fresh = fix?.takeIf { now - it.t < FRESH_MS }
        if (fresh != null) { spot = Spot(fresh.t, fresh.lat, fresh.lon, fresh.acc); fixSince = now; gpsLostSent = false }
        offlineSince = if (online) null else offlineSince ?: now
        if (online) jamSent = false

        if (engine) {
            stoppedSince = null
            if (!running) {
                running = true
                if (fresh == null) fixSince = now      // the gps_lost clock starts at the start
                out.add(if (fresh != null) at(now, "ignition_on", true) else Row(now, null, null, ignition = true, event = "ignition_on"))
            }
        } else if (running) {
            val since = stoppedSince ?: now.also { stoppedSince = it }
            if (now - since >= OFF_MS) {
                running = false; stoppedSince = null
                out.add(at(now, "ignition_off", false))
                spot?.let { out.add(at(now, "parked", false)); moveFrom = it.copy(t = now) }
                lastHeartbeat = now
            }
        }

        val from = moveFrom
        if (from != null && running && fresh != null) {
            val d = Geo.dist(Geo.Fix(from.t, from.lat, from.lon, 0.0), fresh)
            val limit = max(MOVED_M, 2 * max(from.acc ?: 0.0, fresh.acc ?: 0.0))
            if (d > limit) out.add(at(now, "moved_while_off", true,
                mapOf("from_lat" to from.lat, "from_lon" to from.lon, "metres" to Math.round(d), "left_at" to from.t)))
            moveFrom = null
        }

        if (running) {
            if (fresh != null && fresh.t - lastPoint >= POINT_MS) {
                lastPoint = fresh.t
                out.add(Row(fresh.t, fresh.lat, fresh.lon, fresh.acc, fresh.speed * 3.6, fresh.bearing, ignition = true))
            }
            val noGps = fixSince?.let { now - it >= LOST_MS } == true
            if (noGps && !gpsLostSent) { gpsLostSent = true; out.add(at(now, "gps_lost", true)) }
            val noNet = offlineSince?.let { now - it >= LOST_MS } == true
            if (noGps && noNet && !jamSent) {
                jamSent = true
                out.add(at(now, "jamming_suspected", true,
                    mapOf("gps_lost_s" to (now - fixSince!!) / 1000, "offline_s" to (now - offlineSince!!) / 1000)))
            }
        } else if (stoppedSince == null && now - (lastHeartbeat ?: now.also { lastHeartbeat = it }) >= HEARTBEAT_MS) {
            lastHeartbeat = now
            heartbeats++
            out.add(Row(now, fresh?.lat, fresh?.lon, fresh?.acc, ignition = false, event = "heartbeat",
                extra = mapOf("n" to heartbeats)))
        }
        return out
    }

    companion object {
        const val POINT_MS = 5_000L
        const val FRESH_MS = 3_000L
        const val OFF_MS = 10_000L
        const val LOST_MS = 30_000L
        const val HEARTBEAT_MS = 300_000L
        const val MOVED_M = 150.0
    }
}

package com.louij2.s1dash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EcuClockTest {
    @Test fun noEcu_rowsEvery100ms() {
        val c = DataHub.EcuClock.cycle
        val t0 = System.currentTimeMillis()
        // Not live yet (or gone stale): falls back to a 100 ms row.
        Thread.sleep(1100)
        val seen = DataHub.EcuClock.nextRow(c)
        val took = System.currentTimeMillis() - t0 - 1100
        assertEquals(c, seen)
        assertTrue("took $took ms", took in 95..400)
    }

    @Test fun liveEcu_rowPerCycle() {
        DataHub.EcuClock.tick()
        val seen = DataHub.EcuClock.cycle
        val ticker = Thread { Thread.sleep(40); DataHub.EcuClock.tick() }.apply { start() }
        val t0 = System.currentTimeMillis()
        val next = DataHub.EcuClock.nextRow(seen)
        ticker.join()
        assertEquals(seen + 1, next)
        assertTrue(System.currentTimeMillis() - t0 < 200)
    }
}

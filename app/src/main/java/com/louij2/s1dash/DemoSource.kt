package com.louij2.s1dash

import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Made-up but plausible readings, for trying the screens without the car. */
class DemoSource {
    @Volatile private var running = false
    private var thread: Thread? = null
    private val clutch = ClutchModel(mapOf(1 to 120.0, 2 to 62.0, 3 to 40.0, 4 to 30.0, 5 to 24.0, 6 to 20.0))

    fun start() {
        running = true
        thread = Thread({ loop() }, "demo").apply { start() }
    }

    fun stop() {
        running = false
        thread?.interrupt()
        try { thread?.join(500) } catch (_: InterruptedException) {}   // no reading lands after it's stopped
    }

    private fun loop() {
        val t0 = System.currentTimeMillis()
        while (running) {
            val t = (System.currentTimeMillis() - t0) / 1000.0
            // A pull every ~12 s on a slowly warming engine.
            val pull = max(0.0, sin(t * 0.5))
            val oil = min(104.0, 62.0 + t * 0.25)
            // Every third pull the clutch lets go, to show the slip warning.
            val rpm = 1500 + pull * 4800
            val slip = if ((t / PULL_PERIOD_S).toInt() % 3 == 2 && pull > 0.4) 0.08 else 0.0
            DataHub.put("rpm", rpm)
            DataHub.put("ecuSpeed", rpm * (1 - slip) / 40.0)
            DataHub.put("gear", 3.0)
            DataHub.put("torque", 60 + pull * 310)
            DataHub.feedClutch(clutch)
            DataHub.put("ambient", 101.3)
            DataHub.put("ambientBar", 1.013)
            DataHub.put("map", 101.3 + pull * 178 - 55 * (1 - pull))
            DataHub.put("mapSp", 101.3 + pull * 182)
            DataHub.put("boost", (pull * 178 - 55 * (1 - pull)) / 100.0)
            DataHub.put("coolant", min(90.0, 70.0 + t * 0.4))
            DataHub.put("oil", oil)
            DataHub.put("iat", 18 + pull * 9)
            for (c in 1..4) DataHub.put("knock$c", if (pull > 0.9 && c == 3) -1.5 else 0.0)
            DataHub.put("knockAvg", if (pull > 0.9) -0.38 else 0.0)
            DataHub.put("timing", 8 + (1 - pull) * 14)
            DataHub.put("wastegate", 20 + pull * 70)
            DataHub.put("afr", 14.7 - pull * 2.9)
            DataHub.put("lambda", 1.0 - pull * 0.2)
            DataHub.put("lambdaSp", 1.0 - pull * 0.19)
            DataHub.put("lambdaDev", -pull * 0.01)
            DataHub.put("boostDev", -pull * 0.04)
            DataHub.put("ltft", 1.6)
            DataHub.put("stft", 0.8)
            DataHub.put("battery", 14.2)
            DataHub.put("bmVolts", 14.28 - pull * 0.12)
            DataHub.put("bmTemp", 21.0)
            DataHub.put("bmSoc", 100.0)
            DataHub.put("bmCharging", 1.0)
            DataHub.put("hxMode", 2.0)
            DataHub.put("hxLock", 30 + pull * 60)
            DataHub.put("hxLockTarget", 30 + pull * 65)
            DataHub.put("hxClutchTemp", min(70.0, 30 + t * 0.15 + pull * 6))
            DataHub.put("hxModuleTemp", 24.0)
            DataHub.put("hxVolts", 13.9)
            DataHub.put("hxTempProt", 0.0)
            DataHub.put("dtcEcu", 2.0)
            DataHub.put("dtcHaldex", 0.0)
            // Corners left and right, braking into each and pulling out.
            DataHub.put("gLat", sin(t * 0.31) * 0.95)
            DataHub.put("gLon", -pull * 0.45 + max(0.0, -sin(t * 0.5 + 0.6)) * 0.8)
            try { Thread.sleep(100) } catch (_: InterruptedException) { break }
        }
    }

    private companion object {
        const val PULL_PERIOD_S = 4 * Math.PI // sin(t * 0.5)
    }
}

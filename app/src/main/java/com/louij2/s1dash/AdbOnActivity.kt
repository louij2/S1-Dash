package com.louij2.s1dash

import android.app.Activity
import android.os.Bundle
import android.widget.Toast

/**
 * The "ADB on" icon in the apps list (#1307): one tap turns Wireless debugging on, on whatever Wi-Fi the unit
 * is on, because someone chose to. S1 Dash never turns this one off by itself (only what it turned on at home).
 * Needs WRITE_SECURE_SETTINGS, granted once over ADB.
 */
class AdbOnActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Toast.makeText(this, AdbHome.turnOnNow(this), Toast.LENGTH_LONG).show()
        finish()
    }
}

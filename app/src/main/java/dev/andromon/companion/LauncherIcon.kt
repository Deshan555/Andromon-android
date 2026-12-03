// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 The Andromon authors

package dev.andromon.companion

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import java.util.Calendar

/**
 * The home-screen icon: the Christmas one (the robot in a Santa hat) from 22 to 28 December, the
 * usual one the rest of the year. The manifest has one launcher entry for each (activity-aliases of
 * MainActivity); this switches on the one that fits today and switches off the other.
 *
 * Called when the app's process starts and when MainActivity goes to the background, so the icon
 * changes while nobody is looking at the app. The new entry is switched on before the old one goes
 * off, so the app always has an icon in the app drawer. Nothing is done when the right one is
 * already on.
 */
internal object LauncherIcon {
    private const val DEFAULT = "dev.andromon.companion.LauncherDefault"
    private const val CHRISTMAS = "dev.andromon.companion.LauncherChristmas"

    /** 22–28 December, the week around Christmas Day, in the phone's time zone. */
    fun isChristmasWeek(now: Calendar = Calendar.getInstance()): Boolean =
        now.get(Calendar.MONTH) == Calendar.DECEMBER && now.get(Calendar.DAY_OF_MONTH) in 22..28

    fun update(context: Context) {
        val app = context.applicationContext
        val on = if (isChristmasWeek()) CHRISTMAS else DEFAULT
        val off = if (on == CHRISTMAS) DEFAULT else CHRISTMAS
        try {
            set(app, on, true)
            set(app, off, false)
        } catch (e: Exception) {
            // A launcher icon is not worth a crash: leave whichever entry is on.
            android.util.Log.w("LauncherIcon", "Couldn't switch the launcher icon", e)
        }
    }

    private fun set(context: Context, alias: String, enabled: Boolean) {
        val pm = context.packageManager
        val name = ComponentName(context.packageName, alias)
        val now = when (pm.getComponentEnabledSetting(name)) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
            PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> alias == DEFAULT // as the manifest says
            else -> false
        }
        if (now == enabled) return
        pm.setComponentEnabledSetting(
            name,
            if (enabled) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.DONT_KILL_APP,
        )
    }
}

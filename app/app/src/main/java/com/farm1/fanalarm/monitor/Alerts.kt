package com.farm1.fanalarm.monitor

import com.farm1.fanalarm.core.alarm.DeciderState
import com.farm1.fanalarm.core.alarm.Notice
import com.farm1.fanalarm.core.alarm.Ring

/** What FarmMonitor asks the phone to do; implemented with notifications + sound in the alarm package. */
interface Alerts {
    /** Start / update / stop (null) the full-screen alarm. */
    fun setRing(ring: Ring?, state: DeciderState)
    fun notify(notice: Notice)
}

package com.example.bvr

val DURATIONS = listOf(1, 2, 5, 10, 30)

/** A volume press counts only with the screen off and outside the repeat window. */
fun shouldToggle(direction: Int, screenOn: Boolean, now: Long, last: Long) =
    direction != 0 && !screenOn && now - last >= 1500

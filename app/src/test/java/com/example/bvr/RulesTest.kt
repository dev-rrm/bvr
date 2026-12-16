package com.example.bvr

import org.junit.Assert.*
import org.junit.Test

class RulesTest {
    @Test fun screenOffPressToggles() { assertTrue(shouldToggle(1, false, 5000, 0)); assertTrue(shouldToggle(-1, false, 5000, 0)) }
    @Test fun ignoresScreenOnReleaseAndRepeats() {
        assertFalse(shouldToggle(1, true, 5000, 0))
        assertFalse(shouldToggle(0, false, 5000, 0))
        assertFalse(shouldToggle(1, false, 5000, 4000))
    }
    @Test fun offersThirtyMinutes() = assertEquals(30, DURATIONS.last())
}

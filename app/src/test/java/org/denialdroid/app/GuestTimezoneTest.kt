package org.denialdroid.app

import org.junit.Assert.assertEquals
import org.junit.Test

class GuestTimezoneTest {
    @Test fun posixSignAndHalfHour() {
        assertEquals("UTC-08:00",GuestTimezone.posixOffset(8*3600000))
        assertEquals("UTC+05:30",GuestTimezone.posixOffset(-330*60000))
        assertEquals("UTC-05:45",GuestTimezone.posixOffset(345*60000))
        assertEquals("UTC0",GuestTimezone.posixOffset(0))
    }
}

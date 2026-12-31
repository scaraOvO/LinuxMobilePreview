package org.denialdroid.app
import org.junit.Assert.assertEquals
import org.junit.Test
class GuestUiScaleTest {
    @Test fun portraitRoomAndNativeOverride(){
        assertEquals(270,GuestUiScale.choose120(3f,1080,2160,0))
        assertEquals(360,GuestUiScale.choose120(3f,1080,2160,1))
        assertEquals(249,GuestUiScale.choose120(3f,1080,2160,2))
        assertEquals(240,GuestUiScale.choose120(2f,1440,2200,0))
        assertEquals(270,GuestUiScale.choose120(3f,2160,1080,0))
        assertEquals(360,GuestUiScale.choose120(3f,0,0,0))
    }
}

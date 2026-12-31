package org.denialdroid.app

import org.junit.Assert.*
import org.junit.Test

class ImmersiveHostPolicyTest {
    @Test fun fullHeightSidesOnlyOutsideMandatoryZones(){
        val r=ImmersiveHostPolicy.regions(1080,2400,EdgeRegion(0,140,1080,2400),
            EdgeInsets(72,90,72,120),EdgeInsets(0,170,0,100),64)
        assertEquals(listOf(EdgeRegion(0,30,72,2160),EdgeRegion(1008,30,1080,2160)),r)
    }
    @Test fun respectCutoutAndSurfaceOffset(){
        val r=ImmersiveHostPolicy.regions(2400,1080,EdgeRegion(100,40,2400,1040),
            EdgeInsets(72,0,72,0),EdgeInsets(100,0,0,80),64)
        assertEquals(listOf(EdgeRegion(2228,0,2300,960)),r)
    }
    @Test fun hiddenNavStillRequestsSideZones(){
        val r=ImmersiveHostPolicy.regions(100,200,EdgeRegion(0,10,100,200),
            EdgeInsets(),EdgeInsets(0,0,0,20),8)
        assertEquals(listOf(EdgeRegion(0,0,8,170),EdgeRegion(92,0,100,170)),r)
    }
    @Test fun mandatorySideNotExcluded(){
        val r=ImmersiveHostPolicy.regions(100,200,EdgeRegion(0,0,100,200),
            EdgeInsets(10,0,10,0),EdgeInsets(10,0,10,0),8)
        assertTrue(r.isEmpty())
    }
    @Test fun zeroSizeDoesNotRequest(){
        assertTrue(ImmersiveHostPolicy.regions(100,200,EdgeRegion(0,0,0,0),EdgeInsets(),EdgeInsets(),8).isEmpty())
    }
}

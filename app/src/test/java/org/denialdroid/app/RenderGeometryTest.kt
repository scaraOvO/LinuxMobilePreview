package org.denialdroid.app
import org.junit.Test
import org.junit.Assert.*
class RenderGeometryTest {
    @Test fun balancedReducesPixelsPreservesLogicalWidth(){
        val a=RenderGeometry.choose(1080,2172,3f,0,0)
        val b=RenderGeometry.choose(1080,2172,3f,1,0)
        assertEquals(864,b.width);assertEquals(1737,b.height)
        assertTrue(b.width.toLong()*b.height<a.width.toLong()*a.height*65/100)
        assertEquals(a.width*120.0/a.scale120,b.width*120.0/b.scale120,2.0)
    }
    @Test fun landscapeAndLargeDisplay(){
        val a=RenderGeometry.choose(6000,3200,2f,0,2)
        assertEquals(4096,a.width);assertTrue(a.height<=4096)
        assertTrue(a.scale120 in 30..960)
    }
}

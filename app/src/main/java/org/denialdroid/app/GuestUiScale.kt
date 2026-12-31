package org.denialdroid.app

import kotlin.math.floor

/** Logical room for the official Mobile Shell, not a transformed bitmap.
 * Denial negotiates its actual output scale and touch coordinates together.
 * Ref shade width 406.67dp; 480dp leaves room for native-size clock/actions.
 */
object GuestUiScale {
    fun choose120(density: Float,widthPx:Int,heightPx:Int,mode:Int):Int {
        val native=if(density.isFinite()&&density>0f) (density*120).toInt().coerceIn(30,960) else 120
        if(mode==1||widthPx<=0||heightPx<=0)return native
        val logicalMinimum=if(mode==2)520.0 else 480.0
        val shortSide=minOf(widthPx,heightPx)
        val fit=floor(shortSide*120.0/logicalMinimum).toInt().coerceIn(30,960)
        return minOf(native,fit)
    }
}

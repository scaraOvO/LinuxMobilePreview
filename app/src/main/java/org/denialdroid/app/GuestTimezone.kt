package org.denialdroid.app

import java.util.Locale
import kotlin.math.abs

/** POSIX TZ offsets have the opposite sign to UTC offsets. */
object GuestTimezone {
    fun posixOffset(offsetMillis: Int): String {
        val minutes=offsetMillis/60000
        if(minutes==0)return "UTC0"
        val sign=if(minutes>0) "-" else "+"
        val absolute=abs(minutes)
        return String.format(Locale.ROOT,"UTC%s%02d:%02d",sign,absolute/60,absolute%60)
    }
}

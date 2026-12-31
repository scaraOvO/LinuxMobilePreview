package org.denialdroid.app.graphics

import android.view.Surface

/** JNI to an actual Wayland server. No window is rendered until a client commits a buffer. */
object WaylandNative {
    init { System.loadLibrary("ddwayland") }
    external fun start(socketPath:String):Long
    external fun setSurface(handle:Long,surface:Surface?,width:Int,height:Int,guestWidth:Int,guestHeight:Int):Boolean
    external fun setSoftware(handle:Long,force:Boolean)
    external fun renderer(handle:Long):String
    external fun touch(handle:Long,action:Int,id:Int,x:Float,y:Float,time:Long):Boolean
    external fun frames(handle:Long):Long
    external fun wsiProbe(handle:Long,arm:Boolean):Int
    external fun running(handle:Long):Boolean
    external fun text(handle:Long,utf8:ByteArray):Boolean
    external fun stop(handle:Long)
}

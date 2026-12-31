package org.denialdroid.app

/** Reduce actual guest framebuffer work without changing logical UI scale. */
data class RenderGeometry(val width:Int,val height:Int,val scale120:Int) {
    companion object {
        fun choose(width:Int,height:Int,density:Float,quality:Int,scaleMode:Int):RenderGeometry {
            val percent=listOf(100,80,65)[quality.coerceIn(0,2)]
            require(width>0&&height>0)
            val limit=minOf(percent/100.0,4096.0/maxOf(width,height))
            val w=(width*limit).toInt().coerceAtLeast(1)
            val h=(height*limit).toInt().coerceAtLeast(1)
            val logical=GuestUiScale.choose120(density,width,height,scaleMode)
            return RenderGeometry(w,h,(logical*limit).toInt().coerceIn(30,960))
        }
    }
}

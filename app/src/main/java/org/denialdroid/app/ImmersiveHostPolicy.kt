package org.denialdroid.app

/** Pure geometry: only request side-swipe areas that overlap the real guest
 * surface, never top/bottom mandatory gestures or physical cutouts. Android
 * decides whether to honor the request (including its non-immersive limit). */
internal data class EdgeInsets(val left:Int=0,val top:Int=0,val right:Int=0,val bottom:Int=0)
internal data class EdgeRegion(val left:Int,val top:Int,val right:Int,val bottom:Int)
internal object ImmersiveHostPolicy {
    fun regions(windowWidth:Int,windowHeight:Int,surface:EdgeRegion,
                gestures:EdgeInsets,mandatory:EdgeInsets,fallbackWidth:Int):List<EdgeRegion> {
        if(windowWidth<=0||windowHeight<=0||surface.right<=surface.left||surface.bottom<=surface.top)return emptyList()
        val x1=maxOf(surface.left,mandatory.left,0)
        val x2=minOf(surface.right,windowWidth-mandatory.right,windowWidth)
        val y1=maxOf(surface.top,mandatory.top,0)
        val y2=minOf(surface.bottom,windowHeight-mandatory.bottom,windowHeight)
        if(x1>=x2||y1>=y2)return emptyList()
        val leftEnd=minOf(x2,maxOf(gestures.left,fallbackWidth))
        val rightStart=maxOf(x1,windowWidth-maxOf(gestures.right,fallbackWidth))
        return buildList {
            if(leftEnd>x1)add(EdgeRegion(x1-surface.left,y1-surface.top,leftEnd-surface.left,y2-surface.top))
            if(rightStart<x2 && rightStart>=leftEnd)add(EdgeRegion(rightStart-surface.left,y1-surface.top,x2-surface.left,y2-surface.top))
        }
    }
}

package org.denialdroid.app

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.widget.Button
import android.widget.Switch
import android.widget.TextView
import android.graphics.Typeface

/** Material 3-inspired platform-native tokens. No extra runtime or WebView.
 * Filled/tonal stateful controls use proper pressed and disabled feedback. */
object M3Ui {
    val surface=Color.rgb(249,250,246)
    val container=Color.rgb(231,239,233)
    val onSurface=Color.rgb(27,32,29)
    val secondary=Color.rgb(71,87,78)
    val primary=Color.rgb(39,103,83)
    val onPrimary=Color.WHITE
    val primaryContainer=Color.rgb(196,235,216)
    val onPrimaryContainer=Color.rgb(16,54,39)
    val terminalBackground=Color.rgb(15,23,28)
    fun dp(c:Context,v:Int)=(v*c.resources.displayMetrics.density+0.5f).toInt()
    fun shape(c:Context,color:Int,radius:Int=18)=GradientDrawable().apply {
        setColor(color);cornerRadius=dp(c,radius).toFloat()
    }
    fun button(button:Button,filled:Boolean=false,compact:Boolean=false){
        val c=button.context
        val disabled=Color.rgb(224,229,223)
        val normal=if(filled)primary else primaryContainer
        val states=StateListDrawable().apply{
            addState(intArrayOf(-android.R.attr.state_enabled),shape(c,disabled,24))
            addState(intArrayOf(),shape(c,normal,24))
        }
        button.background=RippleDrawable(ColorStateList.valueOf(Color.argb(40,0,0,0)),states,shape(c,Color.WHITE,24))
        button.backgroundTintList=null
        button.setTextColor(ColorStateList(arrayOf(intArrayOf(-android.R.attr.state_enabled),intArrayOf()),intArrayOf(Color.rgb(119,129,123),if(filled)onPrimary else onPrimaryContainer)))
        button.isAllCaps=false;button.textSize=if(compact)13f else 14f
        button.minHeight=dp(c,if(compact)40 else 48);button.minimumHeight=button.minHeight
        button.setPadding(dp(c,if(compact)10 else 14),dp(c,4),dp(c,if(compact)10 else 14),dp(c,4))
        button.elevation=0f;button.stateListAnimator=null
        button.typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL)
    }
    fun tile(button:Button){
        val c=button.context
        fun outlined(color:Int)=GradientDrawable().apply{
            setColor(color);cornerRadius=dp(c,22).toFloat()
            setStroke(dp(c,1),Color.rgb(222,229,222))
        }
        val states=StateListDrawable().apply{
            addState(intArrayOf(-android.R.attr.state_enabled),outlined(Color.rgb(236,239,235)))
            addState(intArrayOf(),outlined(Color.rgb(255,255,252)))
        }
        button.background=RippleDrawable(ColorStateList.valueOf(Color.argb(35,39,103,83)),states,shape(c,Color.WHITE,22))
        button.backgroundTintList=null;button.isAllCaps=false
        button.setTextColor(ColorStateList(arrayOf(intArrayOf(-android.R.attr.state_enabled),intArrayOf()),intArrayOf(Color.rgb(119,129,123),onSurface)))
        button.setPadding(dp(c,18),dp(c,12),dp(c,12),dp(c,12))
        button.textSize=14f;button.elevation=0f;button.stateListAnimator=null
        button.typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL)
    }
    fun switch(view:Switch){
        view.setTextColor(onSurface)
        val states=arrayOf(intArrayOf(android.R.attr.state_checked),intArrayOf())
        view.thumbTintList=ColorStateList(states,intArrayOf(primary,Color.rgb(121,134,126)))
        view.trackTintList=ColorStateList(states,intArrayOf(primaryContainer,Color.rgb(207,217,210)))
        view.minHeight=dp(view.context,48)
    }
    fun title(view:TextView,size:Float=24f){
        view.textSize=size;view.setTextColor(onSurface);view.typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL)
    }
}

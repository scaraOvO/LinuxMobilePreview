package org.denialdroid.app

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.termux.terminal.TerminalColors
import com.termux.terminal.TerminalSession
import com.termux.view.TerminalView
import com.termux.view.TerminalViewClient
import java.util.Properties

/** A real interactive PTY screen, separate from the manager and desktop.
 * Back only detaches this view. Explicit stop affects this mode's PTY alone. */
class TerminalActivity:Activity(),TerminalViewClient,TerminalSessions.Listener {
    companion object{
        private const val ROOT_MODE="root_mode"
        fun intent(context:Context,rootMode:Boolean):Intent=
            Intent(context,TerminalActivity::class.java).putExtra(ROOT_MODE,rootMode)
    }
    private var rootMode=false
    private lateinit var slot:TerminalSessions.Slot
    private lateinit var terminal:TerminalView
    private lateinit var status:TextView
    private lateinit var output:TextView
    private lateinit var log:ScrollView
    private lateinit var startStop:Button
    private lateinit var keys:LinearLayout
    private lateinit var ctrlKey:Button
    private var ctrl=false
    private var textSize=14
    private var observing=false
    private var requestedKeyboard=false
    private fun dp(v:Int)=M3Ui.dp(this,v)
    private fun button(title:String,filled:Boolean=false,action:()->Unit)=Button(this).apply{
        text=title;M3Ui.button(this,filled,true);setOnClickListener{action()}
    }
    private fun label(text:String,size:Float)=TextView(this).apply{
        this.text=text;textSize=size;setTextColor(M3Ui.onSurface)
    }

    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        rootMode=intent.getBooleanExtra(ROOT_MODE,false)
        slot=TerminalSessions.slot(rootMode)
        textSize=savedInstanceState?.getInt("textSize",14)?:14
        val layout=LinearLayout(this).apply{
            orientation=LinearLayout.VERTICAL;setPadding(dp(12),dp(8),dp(12),dp(6));setBackgroundColor(M3Ui.surface)
        }
        val header=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL;gravity=android.view.Gravity.CENTER_VERTICAL}
        header.addView(button("返回"){finish()})
        header.addView(label(if(rootMode)"管理员终端" else "用户终端",22f).apply{
            M3Ui.title(this,22f);setPadding(dp(10),0,dp(4),0)
        },LinearLayout.LayoutParams(0,-2,1f))
        startStop=button("启动",true){toggle()}
        header.addView(startStop)
        layout.addView(header)
        status=label("",13f).apply{setTextColor(M3Ui.secondary);setPadding(dp(4),dp(5),dp(4),dp(5))}
        layout.addView(status)
        layout.addView(label(if(rootMode)"Debian root · 不授予 Android root" else "Debian user · UID 1000",12f).apply{
            setTextColor(M3Ui.secondary);setPadding(dp(4),0,dp(4),dp(5))
        })
        keys=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL}
        fun addKey(key:Button){keys.addView(key,LinearLayout.LayoutParams(0,-2,1f).apply{marginEnd=dp(2)})}
        addKey(button("Esc"){slot.session?.write("\u001b")})
        ctrlKey=button("Ctrl"){ctrl=!ctrl;this@TerminalActivity.ctrlKey.text=if(ctrl)"Ctrl ✓" else "Ctrl"}
        addKey(ctrlKey);addKey(button("Tab"){slot.session?.write("\t")})
        addKey(button("↑"){slot.session?.write("\u001b[A")})
        addKey(button("↓"){slot.session?.write("\u001b[B")})
        addKey(button("键盘"){keyboard()})
        layout.addView(keys,LinearLayout.LayoutParams(-1,-2))
        terminal=object:TerminalView(this@TerminalActivity,null){
            override fun updateSize(){
                val attached=mTermSession
                // A finished PTY has a closed fd; do not resize it.
                if(attached==null||!attached.isRunning)return
                try{super.updateSize()}
                catch(e:RuntimeException){mTermSession=null;mEmulator=null;post{slot.fail(attached,e)}}
                catch(e:LinkageError){mTermSession=null;mEmulator=null;post{slot.fail(attached,e)}}
            }
        }.apply{
            setTerminalViewClient(this@TerminalActivity)
            setTextSize(dp(textSize));setTypeface(Typeface.MONOSPACE)
            setBackgroundColor(M3Ui.terminalBackground)
            TerminalColors.COLOR_SCHEME.updateWith(Properties().apply{
                setProperty("background","#0F171C");setProperty("foreground","#E5EDEA");setProperty("cursor","#90D9BC")
            })
            isFocusableInTouchMode=true
            visibility=View.GONE
        }
        layout.addView(terminal,LinearLayout.LayoutParams(-1,0,1f))
        output=label("",13f).apply{setTextIsSelectable(true);typeface=Typeface.MONOSPACE;setPadding(dp(8),dp(8),dp(8),dp(8))}
        log=ScrollView(this).apply{isFillViewport=true;addView(output)}
        layout.addView(log,LinearLayout.LayoutParams(-1,0,1f))
        layout.addView(label("返回保留当前终端；停止仅结束此终端，不会退出桌面。",12f).apply{
            setTextColor(M3Ui.secondary);setPadding(dp(4),dp(4),dp(4),0)
        })
        setContentView(layout)
    }
    override fun onResume(){
        super.onResume()
        observing=true;slot.attach(this)
        if(slot.state==TerminalSessions.State.IDLE)slot.start(this)
    }
    override fun onPause(){
        observing=false;slot.detach(this)
        if(::terminal.isInitialized){
            terminal.stopTextSelectionMode()
            terminal.mTermSession=null;terminal.mEmulator=null
        }
        ctrl=false;requestedKeyboard=false
        super.onPause()
    }
    override fun onSaveInstanceState(outState:Bundle){outState.putInt("textSize",textSize);super.onSaveInstanceState(outState)}
    private fun toggle(){
        when(slot.state){
            TerminalSessions.State.IDLE,TerminalSessions.State.EXITED,TerminalSessions.State.FAILED->slot.start(this)
            TerminalSessions.State.PREPARING,TerminalSessions.State.READY->slot.stop()
            TerminalSessions.State.RUNNING->AlertDialog.Builder(this)
                .setTitle("停止当前终端？")
                .setMessage("只退出此终端及其 Linux 子进程，其他终端和桌面不受影响。")
                .setPositiveButton("停止"){_,_->slot.stop()}.setNegativeButton("取消",null).show()
            TerminalSessions.State.STOPPING->Unit
        }
    }

    override fun changed(){
        if(!observing||!::terminal.isInitialized)return
        status.text=slot.status
        val s=slot.session
        val attached=s!=null&&s.isRunning&&(slot.state!=TerminalSessions.State.STOPPING||terminal.mTermSession===s)
        startStop.text=when(slot.state){
            TerminalSessions.State.PREPARING,TerminalSessions.State.READY->"取消"
            TerminalSessions.State.RUNNING->"停止"
            TerminalSessions.State.STOPPING->"停止中"
            else->"启动"
        }
        startStop.isEnabled=slot.state!=TerminalSessions.State.STOPPING
        if(attached){
            terminal.visibility=View.VISIBLE;log.visibility=View.GONE;keys.visibility=View.VISIBLE
            if(terminal.mTermSession!==s){terminal.attachSession(s);terminal.requestFocus()}
            if(slot.state==TerminalSessions.State.RUNNING&&!requestedKeyboard){
                requestedKeyboard=true
                terminal.post{if(observing&&slot.state==TerminalSessions.State.RUNNING)keyboard()}
            }
        }else{
            terminal.stopTextSelectionMode();terminal.mTermSession=null;terminal.mEmulator=null;terminal.visibility=View.GONE
            keys.visibility=View.GONE;log.visibility=View.VISIBLE;requestedKeyboard=false
            output.text=listOf(slot.status,slot.transcript).filter{it.isNotEmpty()}.joinToString("\n\n")
            (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(terminal.windowToken,0)
        }
    }
    override fun screenChanged(){if(observing&&slot.session!=null&&terminal.mTermSession===slot.session)terminal.onScreenUpdated()}
    override fun copy(text:String){(getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Linux Terminal",text))}
    override fun paste():String?=(getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).primaryClip?.getItemAt(0)?.coerceToText(this)?.toString()
    private fun keyboard(){
        if(!observing||terminal.mTermSession==null)return
        terminal.requestFocus()
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(terminal,InputMethodManager.SHOW_IMPLICIT)
    }
    override fun onScale(scale:Float):Float{
        if(scale>1.1f||scale<0.9f){textSize=(textSize+if(scale>1)1 else -1).coerceIn(8,32);terminal.setTextSize(dp(textSize));return 1f}
        return scale
    }
    override fun onSingleTapUp(e:MotionEvent){keyboard()}
    override fun shouldBackButtonBeMappedToEscape()=false
    override fun shouldEnforceCharBasedInput()=true
    override fun shouldUseCtrlSpaceWorkaround()=false
    override fun isTerminalViewSelected()=observing&&terminal.mTermSession!=null
    override fun copyModeChanged(copyMode:Boolean){}
    override fun onKeyDown(keyCode:Int,e:KeyEvent,session:TerminalSession?)=false
    override fun onKeyUp(keyCode:Int,e:KeyEvent)=false
    override fun onLongPress(event:MotionEvent)=false
    override fun readControlKey():Boolean{val was=ctrl;ctrl=false;ctrlKey.text="Ctrl";return was}
    override fun readAltKey()=false
    override fun readShiftKey()=false
    override fun readFnKey()=false
    override fun onCodePoint(codePoint:Int,ctrlDown:Boolean,session:TerminalSession?)=false
    override fun onEmulatorSet(){}
    override fun logError(tag:String,message:String){android.util.Log.e(tag,message)}
    override fun logWarn(tag:String,message:String){android.util.Log.w(tag,message)}
    override fun logInfo(tag:String,message:String){}
    override fun logDebug(tag:String,message:String){}
    override fun logVerbose(tag:String,message:String){}
    override fun logStackTraceWithMessage(tag:String,message:String,e:Exception){android.util.Log.e(tag,message,e)}
    override fun logStackTrace(tag:String,e:Exception){android.util.Log.e(tag,"Terminal",e)}
}

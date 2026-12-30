package org.denialdroid.app.graphics

import android.app.Activity
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.system.Os
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.text.InputType
import android.view.KeyEvent
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Spinner
import android.widget.ArrayAdapter
import org.denialdroid.app.LinuxRuntime
import org.denialdroid.app.RootfsManager
import org.denialdroid.app.RootfsArchive
import java.io.File
import java.util.UUID

/** Actual single-toplevel Wayland/SHM Surface MVP; not Denial Mobile. */
class GraphicsActivity:Activity(),SurfaceHolder.Callback {
    private lateinit var fs:RootfsManager
    private lateinit var runtime:LinuxRuntime
    private lateinit var display:SurfaceView
    private lateinit var status:TextView
    private lateinit var transcript:TextView
    private lateinit var launch:Button
    private lateinit var install:Button
    private lateinit var stop:Button
    private lateinit var ime:Button
    private lateinit var clientChoice:Spinner
    private val clientPrograms=listOf("weston-simple-shm","weston-eventdemo","gtk4-demo","denial-present-smoke")
    private lateinit var graphicsDir:File
    private val main=Handler(Looper.getMainLooper())
    private var handle:Long=0
    private var surfaceReady=false
    private var worker:Thread?=null
    private val log=StringBuilder()
    private var serverError:String?=null
    private var destroyed=false
    private fun dp(v:Int)=(v*resources.displayMetrics.density+0.5f).toInt()
    private val monitor=object:Runnable{
        override fun run(){
            if(destroyed)return
            update()
            main.postDelayed(this,500)
        }
    }
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        try { createUi() }
        catch(e:RuntimeException){
            setContentView(TextView(this).apply {
                text="Wayland 图形实验启动失败：\n${e.stackTraceToString()}"
                setTextColor(Color.WHITE);setTextIsSelectable(true)
            })
        }
    }
    private fun createUi(){
        fs=RootfsManager(this);runtime=LinuxRuntime(this,fs)
        graphicsDir=File(fs.base,"wl-"+UUID.randomUUID().toString().take(8))
        check(graphicsDir.mkdir()){ "无法创建私有 Wayland 目录" }
        Os.chmod(graphicsDir.absolutePath,448) // 0700
        val layout=LinearLayout(this).apply{
            orientation=LinearLayout.VERTICAL;setBackgroundColor(Color.rgb(13,20,32))
        }
        status=TextView(this).apply{ setTextColor(Color.WHITE);textSize=15f;setPadding(dp(8),dp(4),dp(8),dp(4)) }
        layout.addView(status)
        clientChoice=Spinner(this).apply{
            adapter=ArrayAdapter(this@GraphicsActivity,android.R.layout.simple_spinner_dropdown_item,
                listOf("Weston SHM (真实共享内存测试)","Weston Event Demo (输入测试)","GTK4 Demo (实验，兼容性未知)","Stage 3 原生 Rust 呈现链路自检（不是 Denial 桌面）"))
        }
        layout.addView(clientChoice)
        val buttons=LinearLayout(this)
        install=Button(this).apply{ text="安装真实客户端";isAllCaps=false;setOnClickListener{installClient()} }
        launch=Button(this).apply{ text="运行客户端";isAllCaps=false;setOnClickListener{launchClient()} }
        stop=Button(this).apply{ text="停止客户端";isAllCaps=false;setOnClickListener{runtime.cancel();worker?.interrupt()} }
        buttons.addView(install,LinearLayout.LayoutParams(0,-2,1f))
        buttons.addView(launch,LinearLayout.LayoutParams(0,-2,1f))
        buttons.addView(stop,LinearLayout.LayoutParams(0,-2,1f))
        ime=Button(this).apply { text="输入法";isAllCaps=false;setOnClickListener{showIme()} }
        buttons.addView(ime,LinearLayout.LayoutParams(0,-2,1f))
        layout.addView(buttons)
        display=object:SurfaceView(this@GraphicsActivity){
            override fun onCheckIsTextEditor()=true
            override fun onCreateInputConnection(outAttrs:EditorInfo):InputConnection {
                outAttrs.inputType=InputType.TYPE_CLASS_TEXT
                outAttrs.imeOptions=EditorInfo.IME_FLAG_NO_EXTRACT_UI
                return object:BaseInputConnection(this,false){
                    private var composing=""
                    override fun setComposingText(text:CharSequence?,newCursorPosition:Int):Boolean{
                        // Keep IME composition local; only actual committed UTF-8 is sent.
                        composing=text?.toString().orEmpty();return true
                    }
                    override fun commitText(text:CharSequence?,newCursorPosition:Int):Boolean{
                        composing="";return sendText(text?.toString().orEmpty())
                    }
                    override fun finishComposingText():Boolean{
                        val t=composing;composing="";return t.isEmpty()||sendText(t)
                    }
                    override fun deleteSurroundingText(beforeLength:Int,afterLength:Int):Boolean{
                        // No guessed keystrokes. Until actual delete protocol is wired, refuse.
                        composing="";return false
                    }
                    override fun sendKeyEvent(event:KeyEvent):Boolean = false
                }
            }
        }.apply{
            isFocusable=true;isFocusableInTouchMode=true
            holder.setFormat(PixelFormat.RGBA_8888);holder.addCallback(this@GraphicsActivity)
        }
        display.setOnTouchListener{_,e->sendTouch(e)}
        layout.addView(display,LinearLayout.LayoutParams(-1,0,1f))
        transcript=TextView(this).apply { textSize=12f;setTextColor(Color.rgb(190,210,220));setPadding(dp(8),dp(2),dp(8),dp(4));setTextIsSelectable(true) }
        val scroll=ScrollView(this).apply { addView(transcript) }
        layout.addView(scroll,LinearLayout.LayoutParams(-1,dp(130)))
        setContentView(layout)
        append("阶段 2 实验：Surface 只呈现真实 Wayland SHM 客户端提交的像素。不是 Denial 桌面。安装 weston 与 simple-shm 需网络。")
        main.post(monitor)
    }
    private fun append(s:String){
        main.post{if(destroyed)return@post;log.append(s).append('\n');if(log.length>32000)log.delete(0,log.length-28000);transcript.text=log}
    }
    private fun update(){
        val count=if(handle!=0L)try{WaylandNative.frames(handle)}catch(_:Throwable){0L}else 0L
        if(handle!=0L&&!WaylandNative.running(handle))serverError="事件循环已退出"
        status.text=when {
            serverError!=null -> "Wayland server 错误：$serverError"
            handle==0L -> "等待 Android Surface"
            else -> "真实 Wayland server · 软件 SHM · 已提交帧 $count · ${if(worker!=null)"运行中" else "等待客户"}"
        }
        install.isEnabled=handle!=0L&&serverError==null&&worker==null&&fs.ready
        launch.isEnabled=handle!=0L&&serverError==null&&worker==null&&fs.ready
        stop.isEnabled=worker!=null
        ime.isEnabled=handle!=0L&&serverError==null
        clientChoice.isEnabled=worker==null
    }
    override fun surfaceCreated(holder:SurfaceHolder){surfaceReady=true}
    override fun surfaceChanged(holder:SurfaceHolder,format:Int,width:Int,height:Int){
        if(destroyed||width<=0||height<=0)return
        surfaceReady=true
        try{
            if(handle==0L){
                handle=WaylandNative.start(File(graphicsDir,"wayland-0").absolutePath)
                check(handle!=0L){"无法绑定私有 Wayland socket"}
                append("真实 Wayland server 已创建，等待实际 Linux 客户端。")
            }
            check(WaylandNative.setSurface(handle,holder.surface,width,height)){"ANativeWindow 设置失败"}
            serverError=null
        }catch(e:Throwable){
            serverError=e.message?:e.javaClass.simpleName;append("启动或显示失败：$serverError")
            if(handle!=0L){WaylandNative.stop(handle);handle=0}
        }
        update()
    }
    override fun surfaceDestroyed(holder:SurfaceHolder){
        surfaceReady=false
        if(handle!=0L)WaylandNative.setSurface(handle,null,0,0)
    }
    private fun showIme(){
        display.requestFocus()
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(display,InputMethodManager.SHOW_IMPLICIT)
        append("输入法提交仅送给启用了真实 Wayland text-input-v3 的聚焦应用。simple-shm 不接受文本。")
    }
    private fun sendText(text:String):Boolean{
        if(text.isEmpty())return true
        if(handle==0L)return false
        return try{
            val accepted=WaylandNative.text(handle,text.toByteArray(Charsets.UTF_8))
            if(!accepted)append("文本未排队：客户端未启用聚焦 text-input-v3，或系统不支持。")
            accepted
        }
        catch(e:LinkageError){append("当前构建未启用 text-input-v3");false}
    }
    private fun sendTouch(e:MotionEvent):Boolean{
        if(handle==0L||!surfaceReady)return false
        val a=e.actionMasked
        when(a){
            MotionEvent.ACTION_DOWN,MotionEvent.ACTION_POINTER_DOWN -> {
                val i=e.actionIndex;WaylandNative.touch(handle,0,e.getPointerId(i),e.getX(i),e.getY(i),e.eventTime)
            }
            MotionEvent.ACTION_UP,MotionEvent.ACTION_POINTER_UP -> {
                val i=e.actionIndex;WaylandNative.touch(handle,1,e.getPointerId(i),e.getX(i),e.getY(i),e.eventTime)
            }
            MotionEvent.ACTION_MOVE -> for(i in 0 until e.pointerCount) WaylandNative.touch(handle,2,e.getPointerId(i),e.getX(i),e.getY(i),e.eventTime)
            MotionEvent.ACTION_CANCEL -> WaylandNative.touch(handle,3,0,0f,0f,e.eventTime)
        }
        return true
    }
    private fun work(block:()->Unit){
        if(worker!=null||handle==0L)return
        worker=Thread({
            try{runtime.prepare();block()}
            catch(e:Exception){append("失败：${e.message}")}
            finally{main.post{worker=null;update()}}
        },"DenialDroid-WaylandClient").also{it.start()}
        update()
    }
    private fun installClient(){
        val chosen=clientPrograms[clientChoice.selectedItemPosition.coerceIn(0,clientPrograms.lastIndex)]
        val packages=if(chosen=="gtk4-demo")"gtk-4-examples wayland-utils" else "weston wayland-utils"
        work{
            if(chosen=="denial-present-smoke"){
                append("原生 ARM64 GNU/Linux Rust 测试程序和库已由 APK 安全复制到 guest 准备目录；无需 APT。请选择运行。")
                return@work
            }
            append("APT 正在安装 Debian 官方包 $packages…")
            val update=runtime.refreshApt(::append)
            if(update!=0){append("APT 更新退出码 $update");return@work}
            val rc=runtime.run(true,listOf("/bin/sh","-c","apt-get install -y --no-install-recommends $packages && test -x /usr/bin/$chosen"),::append,false)
            append("安装退出码 $rc")
        }
    }
    private fun launchClient(){
        val chosen=clientPrograms[clientChoice.selectedItemPosition.coerceIn(0,clientPrograms.lastIndex)]
        work{
            val internal=chosen=="denial-present-smoke"
            if(!internal&&!File(fs.root,"usr/bin/$chosen").canExecute()){
                append("未安装 $chosen；请先安装真实客户端。");return@work
            }
            check(runtime.ensureUser(::append)){"Debian user 不可用"}
            // For GTK prefer software Cairo baseline, not a claim that GTK/GPU works.
            val command=when {
                internal->{append("执行真正 ARM64 GNU/Linux Rust 来宾客户端，发送测试色块并等待实际 Wayland frame/release。不是 Denial UI。");listOf("/run/denialdroid/denial-present-smoke")}
                chosen=="gtk4-demo"->listOf("/usr/bin/env","GSK_RENDERER=cairo","/usr/bin/$chosen")
                else->listOf("/usr/bin/$chosen")
            }
            val rc=runtime.run(false,command,::append,true,graphicsDir)
            append("真实客户端退出码 $rc")
        }
    }
    override fun onDestroy(){
        destroyed=true;main.removeCallbacks(monitor);if(::runtime.isInitialized)runtime.cancel();worker?.interrupt()
        if(handle!=0L){WaylandNative.stop(handle);handle=0}
        try{if(::graphicsDir.isInitialized)RootfsArchive.deleteTree(graphicsDir.toPath())}catch(_:Exception){}
        super.onDestroy()
    }
}

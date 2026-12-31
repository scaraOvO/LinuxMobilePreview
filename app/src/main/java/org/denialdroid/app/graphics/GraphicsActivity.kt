package org.denialdroid.app.graphics

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.system.Os
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.Gravity
import android.view.WindowInsets
import android.view.View
import android.view.WindowManager
import android.text.TextUtils
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.text.InputType
import android.view.KeyEvent
import android.widget.Button
import android.widget.FrameLayout
import android.widget.Toast
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Spinner
import android.widget.Switch
import android.widget.ArrayAdapter
import org.denialdroid.app.LinuxRuntime
import org.denialdroid.app.RootfsManager
import org.denialdroid.app.RootfsArchive
import org.denialdroid.app.RenderGeometry
import org.denialdroid.app.ImmersiveHostPolicy
import org.denialdroid.app.EdgeRegion
import org.denialdroid.app.EdgeInsets
import org.denialdroid.app.SessionLog
import org.denialdroid.app.CrashReports
import java.io.File
import java.util.UUID
import java.util.Locale
import java.text.SimpleDateFormat
import java.util.Date
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

/** Real Android Wayland/SHM host for standalone clients and the official Denial Mobile Shell. */
class GraphicsActivity:Activity(),SurfaceHolder.Callback {
    private lateinit var fs:RootfsManager
    private lateinit var runtime:LinuxRuntime
    private lateinit var display:SurfaceView
    private lateinit var status:TextView
    private lateinit var transcript:TextView
    private lateinit var logScroll:ScrollView
    private lateinit var launch:Button
    private lateinit var install:Button
    private lateinit var stop:Button
    private lateinit var ime:Button
    private lateinit var qualityChoice:Spinner
    private lateinit var borderSwitch:Switch
    private var geometry:RenderGeometry?=null
    private var autoStartPending=true
    private lateinit var scaleChoice:Spinner
    private lateinit var gpuChoice:Spinner
    private lateinit var guestGpuChoice:Spinner
    private var lastRenderer=""
    @Volatile private var guestRendererStatus="未启动"
    private lateinit var installApps:Button
    private lateinit var controlDialog:AlertDialog
    private lateinit var logsDialog:AlertDialog
    private lateinit var graphicsDir:File
    private val main=Handler(Looper.getMainLooper())
    private var handle:Long=0
    private var surfaceReady=false
    private var worker:Thread?=null
    @Volatile private var stopRequested=false
    private val log=SessionLog()
    private var pendingExport:String?=null
    private val exportRequest=4711
    private lateinit var immersiveSwitch:Switch
    private var immersive=false
    private var guestInputActive=false
    private var resumed=false
    private var fullScreenInitialized=false
    private val gpuDiagnostics=LinkedHashSet<String>()
    private val windowDiagnostics=LinkedHashSet<String>()
    private fun allDiagnostics()=gpuDiagnostics.toList()+windowDiagnostics.toList()
    private var logRefreshScheduled=false
    private val logQueue=ArrayDeque<String>()
    private val logLock=Any()
    private var logDrainScheduled=false
    private var logOverflow=0
    private val logDrain=Runnable { drainLogs() }
    private var serverError:String?=null
    private var destroyed=false
    private fun dp(v:Int)=(v*resources.displayMetrics.density+0.5f).toInt()
    private val monitor=object:Runnable{
        override fun run(){
            if(destroyed||!::status.isInitialized||!::logsDialog.isInitialized)return
            update()
            main.postDelayed(this,1000)
        }
    }
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        // Return to the proven non-edge-to-edge startup path. Immersion is
        // an explicit session-only action after the real Surface is ready.
        try { createUi() }
        catch(e:Exception){ showStartupFailure(e) }
        catch(e:LinkageError){ showStartupFailure(e) }
    }
    private fun showStartupFailure(error:Throwable){
        CrashReports.record(this,"Graphics startup",error)
        main.removeCallbacks(monitor)
        val report=error.stackTraceToString()
        val layout=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(dp(12),dp(12),dp(12),dp(12))}
        layout.addView(Button(this).apply{text="复制启动异常";setOnClickListener{
            (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Graphics startup error",report))
        }})
        layout.addView(Button(this).apply{text="返回管理界面";setOnClickListener{finish()}})
        layout.addView(ScrollView(this).apply{addView(TextView(this@GraphicsActivity).apply{
            text="Wayland 图形实验启动失败：\n$report";setTextColor(Color.rgb(28,42,50));setTextIsSelectable(true)
        })},LinearLayout.LayoutParams(-1,0,1f))
        setContentView(layout)
    }
    @Suppress("DEPRECATION")
    private fun applyBars(){
        if(!fullScreenInitialized)return
        // API 28-targeted preview: use the longstanding immersive sticky
        // flags only after user opts in. No pre-attach insets controller or
        // forced edge-to-edge layout. Mandatory Android gestures remain.
        try {
            val decor=window.decorView
            val flags=View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            decor.systemUiVisibility=if(immersive)(decor.systemUiVisibility or flags) else (decor.systemUiVisibility and flags.inv())
            window.setSoftInputMode(if(immersive)WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING else WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }catch(e:RuntimeException){
            CrashReports.record(this,"Immersive system bars",e);immersive=false
            if(::immersiveSwitch.isInitialized && immersiveSwitch.isChecked)immersiveSwitch.isChecked=false
            if(::logsDialog.isInitialized)appendLog("全屏设置失败，已回退："+e.message)
        }catch(e:LinkageError){
            CrashReports.record(this,"Immersive system bars",e);immersive=false
            if(::immersiveSwitch.isInitialized && immersiveSwitch.isChecked)immersiveSwitch.isChecked=false
        }
    }
    private fun updateGestureExclusions(){
        if(!fullScreenInitialized||!::display.isInitialized)return
        try {
            val insets=display.rootWindowInsets
            val requested=if(!immersive||!guestInputActive||!resumed||!hasWindowFocus()||insets==null||
                insets.isVisible(WindowInsets.Type.ime()))emptyList() else {
                val loc=IntArray(2);display.getLocationInWindow(loc)
                val mandatory=insets.getInsets(WindowInsets.Type.mandatorySystemGestures())
                val gestures=insets.getInsets(WindowInsets.Type.systemGestures())
                val decor=window.decorView
                ImmersiveHostPolicy.regions(decor.width,decor.height,
                    EdgeRegion(loc[0],loc[1],loc[0]+display.width,loc[1]+display.height),
                    EdgeInsets(gestures.left,gestures.top,gestures.right,gestures.bottom),
                    EdgeInsets(mandatory.left,mandatory.top,mandatory.right,mandatory.bottom),dp(28))
                    .map{Rect(it.left,it.top,it.right,it.bottom)}
            }
            if(display.systemGestureExclusionRects!=requested)display.systemGestureExclusionRects=requested
        }catch(e:RuntimeException){
            CrashReports.record(this,"Optional gesture exclusions",e)
        }catch(e:LinkageError){CrashReports.record(this,"Optional gesture exclusions",e)}
    }
    private fun setGuestInput(active:Boolean){
        main.post {
            if(destroyed)return@post
            guestInputActive=active;updateGestureExclusions()
        }
    }
    override fun onResume(){super.onResume();resumed=true;applyBars();updateGestureExclusions()}
    override fun onPause(){resumed=false;updateGestureExclusions();super.onPause()}
    override fun onWindowFocusChanged(hasFocus:Boolean){
        super.onWindowFocusChanged(hasFocus)
        if(hasFocus)applyBars()
        updateGestureExclusions()
    }
    @Deprecated("Legacy back handling retained for target 28")
    override fun onBackPressed(){
        if(worker!=null&&::controlDialog.isInitialized){
            // Unexcluded Android Back must not abruptly terminate the Linux session.
            if(!controlDialog.isShowing)controlDialog.show()
        }else super.onBackPressed()
    }
    private fun createUi(){
        fs=RootfsManager(this);runtime=LinuxRuntime(this,fs)
        graphicsDir=File(fs.base,"wl-"+UUID.randomUUID().toString().take(8))
        check(graphicsDir.mkdir()){ "无法创建私有 Wayland 目录" }
        Os.chmod(graphicsDir.absolutePath,448) // 0700
        val layout=LinearLayout(this).apply{
            orientation=LinearLayout.VERTICAL;setBackgroundColor(Color.rgb(244,246,250))
        }
        // Only a small, stable toolbar consumes preview space. Dialogs do
        // not re-layout the live Surface or invalidate its negotiated epoch.
        val bar=LinearLayout(this).apply {
            orientation=LinearLayout.HORIZONTAL
            gravity=Gravity.CENTER_VERTICAL
            setPadding(dp(4),0,dp(4),0)
        }
        status=TextView(this).apply {
            setTextColor(Color.rgb(28,42,50));textSize=13f
            maxLines=2;ellipsize=TextUtils.TruncateAt.END
            setPadding(dp(4),0,dp(4),0)
        }
        bar.addView(status,LinearLayout.LayoutParams(0,-1,1f))
        fun compactButton(label:String,onClick:()->Unit)=Button(this,null,android.R.attr.borderlessButtonStyle).apply {
            text=label;isAllCaps=false;textSize=13f
            minimumWidth=0;minWidth=0;minimumHeight=dp(40);minHeight=0
            setPadding(dp(8),0,dp(8),0)
            setOnClickListener{onClick()}
        }
        bar.addView(compactButton("设置"){controlDialog.show();update()},LinearLayout.LayoutParams(-2,-1))
        stop=compactButton("停止"){stopRequested=true;runtime.cancel();worker?.interrupt()}
        bar.addView(stop,LinearLayout.LayoutParams(-2,-1))
        bar.addView(compactButton("键盘"){showIme()},LinearLayout.LayoutParams(-2,-1))
        bar.addView(compactButton("日志"){showLogs()},LinearLayout.LayoutParams(-2,-1))
        layout.addView(bar,LinearLayout.LayoutParams(-1,dp(44)))

        val controls=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            setPadding(dp(18),dp(8),dp(18),dp(12))
        }
        fun section(title:String){
            controls.addView(TextView(this).apply{
                text=title;textSize=16f;setTextColor(Color.rgb(38,103,98))
                setPadding(0,dp(14),0,dp(5))
                setTypeface(null,android.graphics.Typeface.BOLD)
            },LinearLayout.LayoutParams(-1,-2))
        }
        val settings=getSharedPreferences("graphics",MODE_PRIVATE)
        section("显示")
        qualityChoice=Spinner(this).apply {
            adapter=ArrayAdapter(this@GraphicsActivity,android.R.layout.simple_spinner_dropdown_item,
                listOf("清晰 · 100%","均衡 · 80%（推荐）","省电 / 流畅 · 65%"))
            setSelection(settings.getInt("quality",1).coerceIn(0,2))
        }
        controls.addView(TextView(this).apply{text="真实 Linux 渲染分辨率（停止桌面后调整）"})
        controls.addView(qualityChoice,LinearLayout.LayoutParams(-1,-2))
        borderSwitch=Switch(this).apply{
            text="上下触控安全边框";isChecked=settings.getBoolean("safe_borders",false)
            setOnCheckedChangeListener{_,enabled->
                if(worker==null&&this@GraphicsActivity::display.isInitialized){
                    settings.edit().putBoolean("safe_borders",enabled).apply()
                    applySafeBorders()
                }
            }
        }
        controls.addView(borderSwitch,LinearLayout.LayoutParams(-1,-2))
        controls.addView(TextView(this).apply{text="上下各留 20dp，减少从 Android 屏幕边缘开始的手势误触。系统强制退出手势仍保留。";textSize=12f})
        scaleChoice=Spinner(this).apply {
            adapter=ArrayAdapter(this@GraphicsActivity,android.R.layout.simple_spinner_dropdown_item,
                listOf("自动适配（至少 480dp，推荐）","原手机 DPI","更紧凑（至少 520dp）"))
            setSelection(settings.getInt("guest_scale",0).coerceIn(0,2))
        }
        section("渲染模式")
        controls.addView(TextView(this).apply {text="Denial 显示缩放（重启客户端生效）"})
        controls.addView(scaleChoice,LinearLayout.LayoutParams(-1,-2))
        gpuChoice=Spinner(this).apply {
            adapter=ArrayAdapter(this@GraphicsActivity,android.R.layout.simple_spinner_dropdown_item,
                listOf("自动 Android EGL/GLES（推荐）","CPU SHM 软件呈现"))
            val settings=getSharedPreferences("graphics",MODE_PRIVATE)
            setSelection(if(settings.getBoolean("cpu_present",false))1 else 0)
            onItemSelectedListener=object:android.widget.AdapterView.OnItemSelectedListener {
                override fun onNothingSelected(parent:android.widget.AdapterView<*>?) {}
                override fun onItemSelected(parent:android.widget.AdapterView<*>?,view:android.view.View?,position:Int,id:Long){
                    settings.edit().putBoolean("cpu_present",position==1).apply()
                    if(handle!=0L)WaylandNative.setSoftware(handle,position==1)
                }
            }
        }
        controls.addView(TextView(this).apply {text="宿主 Surface 呈现后端（不是 Linux GPU 驱动）"})
        controls.addView(gpuChoice,LinearLayout.LayoutParams(-1,-2))
        guestGpuChoice=Spinner(this).apply{
            adapter=ArrayAdapter(this@GraphicsActivity,android.R.layout.simple_spinner_dropdown_item,
                listOf("软件兼容","Shell GPU + 应用软件（推荐）","Shell + 应用 GPU（自动验证）"))
            setSelection(settings.getInt("guest_gpu",1).coerceIn(0,2))
        }
        controls.addView(TextView(this).apply{text="Linux 来宾渲染（重启客户端生效）"})
        controls.addView(guestGpuChoice,LinearLayout.LayoutParams(-1,-2))
        section("手势")
        immersiveSwitch=Switch(this).apply{
            text="沉浸式全屏";isChecked=immersive
            setOnCheckedChangeListener{_,enabled->
                if(worker!=null)return@setOnCheckedChangeListener
                immersive=enabled
                fullScreenInitialized=true
                applyBars();updateGestureExclusions()
                appendLog("Android 沉浸模式："+if(immersive)"开启（本次会话）" else "关闭")

            }
        }
        controls.addView(immersiveSwitch,LinearLayout.LayoutParams(-1,-2))
        controls.addView(TextView(this).apply{
            text="停止桌面后可开启全屏；Android 仍保留系统退出手势。"
            textSize=12f;setPadding(0,dp(4),0,dp(5))
        },LinearLayout.LayoutParams(-1,-2))
        section("桌面")
        install=Button(this).apply {
            text="安装 / 修复 Denial 桌面";isAllCaps=false
            setOnClickListener{controlDialog.dismiss();installClient();showLogs()}
        }
        launch=Button(this).apply {
            text="启动桌面";isAllCaps=false
            setOnClickListener{controlDialog.dismiss();launchClient()}
        }
        ime=Button(this).apply {
            text="打开 Android 输入法";isAllCaps=false
            setOnClickListener{controlDialog.dismiss();showIme()}
        }
        installApps=Button(this).apply {
            text="安装 Settings 与 Kitty";isAllCaps=false
            setOnClickListener {
                controlDialog.dismiss()
                work {
                    appendLog("安装真实 Settings、Kitty 和 Debian Mesa Vulkan 软件回退；不覆盖已有未知文件。")
                    val rc=runtime.installDenialApps(::appendLog)
                    appendLog("窗口测试应用安装退出码 $rc")
                }
                showLogs()
            }
        }
        
        controls.addView(install,LinearLayout.LayoutParams(-1,-2))
        controls.addView(installApps,LinearLayout.LayoutParams(-1,-2))
        controls.addView(launch,LinearLayout.LayoutParams(-1,-2))
        controls.addView(ime,LinearLayout.LayoutParams(-1,-2))
        controls.addView(Button(this).apply {
            text="Android ↔ Linux 文件交换";isAllCaps=false
            setOnClickListener{controlDialog.dismiss();startActivity(Intent(this@GraphicsActivity,org.denialdroid.app.SharedFilesActivity::class.java))}
        },LinearLayout.LayoutParams(-1,-2))
        controls.addView(Button(this).apply {
            text="停止并返回 Android 管理界面";isAllCaps=false
            setOnClickListener{controlDialog.dismiss();stopRequested=true;runtime.cancel();worker?.interrupt();finish()}
        },LinearLayout.LayoutParams(-1,-2))
        controlDialog=AlertDialog.Builder(this)
            .setTitle("桌面设置")
            .setView(ScrollView(this).apply { addView(controls) })
            .setNegativeButton("关闭",null)
            .create()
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
        display.addOnLayoutChangeListener{_,_,_,_,_,_,_,_,_->updateGestureExclusions()}
        layout.addView(display,LinearLayout.LayoutParams(-1,0,1f))
        applySafeBorders()
        // Logs are a separate real-time dialog, not a second pane beside
        // the guest view. Keep the transcript even when its dialog is closed.
        transcript=TextView(this).apply {
            textSize=12f;setPadding(dp(12),dp(8),dp(12),dp(8))
            setTextIsSelectable(true)
        }
        logScroll=ScrollView(this).apply { addView(transcript) }
        val logPanel=FrameLayout(this).apply {
            addView(logScroll,FrameLayout.LayoutParams(-1,
                (resources.displayMetrics.heightPixels*0.66f).toInt().coerceAtLeast(dp(200))))
        }
        logsDialog=AlertDialog.Builder(this).setTitle("实时运行日志")
            .setView(logPanel)
            .setNeutralButton("复制",null)
            .setNegativeButton("导出 TXT",null)
            .setPositiveButton("关闭",null)
            .create()
        setContentView(layout)
        appendLog("Linux Mobile · 真实 Denial 桌面 / Debian ARM64。")
        fun bindChoice(spinner:Spinner,key:String,resize:Boolean=false){
            spinner.onItemSelectedListener=object:android.widget.AdapterView.OnItemSelectedListener{
                override fun onNothingSelected(parent:android.widget.AdapterView<*>?){}
                override fun onItemSelected(parent:android.widget.AdapterView<*>?,view:View?,position:Int,id:Long){
                    settings.edit().putInt(key,position).apply()
                    if(resize&&worker==null&&surfaceReady&&handle!=0L)reconfigureSurface()
                }
            }
        }
        bindChoice(qualityChoice,"quality",true)
        bindChoice(scaleChoice,"guest_scale")
        bindChoice(guestGpuChoice,"guest_gpu")
        main.post(monitor)
    }
    private fun applySafeBorders(){
        val params=display.layoutParams as? LinearLayout.LayoutParams ?:return
        val edge=if(borderSwitch.isChecked)dp(20) else 0
        if(params.topMargin!=edge||params.bottomMargin!=edge){
            params.topMargin=edge;params.bottomMargin=edge;display.layoutParams=params
        }
    }
    private fun reconfigureSurface(){
        if(!display.holder.surface.isValid)return
        val bounds=display.holder.surfaceFrame
        if(bounds.width()>0&&bounds.height()>0&&RenderGeometry.choose(bounds.width(),bounds.height(),resources.displayMetrics.density,qualityChoice.selectedItemPosition,scaleChoice.selectedItemPosition)!=geometry)
            surfaceChanged(display.holder,PixelFormat.RGBA_8888,bounds.width(),bounds.height())
    }
    private fun showLogs(){
        drainLogs()
        logsDialog.show()
        transcript.text=allDiagnostics().joinToString("\n")+"\n--- recent log ---\n"+log.recent()
        logsDialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener{
            (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                .setPrimaryClip(ClipData.newPlainText("Linux Mobile Preview",allDiagnostics().joinToString("\n")+"\n--- recent log ---\n"+log.recent()))
            Toast.makeText(this,"日志已复制",Toast.LENGTH_SHORT).show()
        }
        logsDialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener{exportLog()}
        logScroll.post { logScroll.fullScroll(android.view.View.FOCUS_DOWN) }
    }
    private fun exportLog(){
        if(pendingExport!=null)return
        drainLogs()
        pendingExport=log.export(allDiagnostics())
        val date=SimpleDateFormat("yyyyMMdd-HHmmss",Locale.US).format(Date())
        try{
            startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply{
                addCategory(Intent.CATEGORY_OPENABLE);type="text/plain"
                putExtra(Intent.EXTRA_TITLE,"DenialDroid-$date.txt")
            },exportRequest)
        }catch(e:RuntimeException){
            pendingExport=null;Toast.makeText(this,"无法打开文件选择器：${e.message}",Toast.LENGTH_LONG).show()
        }
    }
    @Deprecated("Storage Access Framework result")
    override fun onActivityResult(requestCode:Int,resultCode:Int,data:Intent?){
        super.onActivityResult(requestCode,resultCode,data)
        if(requestCode!=exportRequest)return
        val contents=pendingExport;pendingExport=null
        val uri=data?.data
        if(resultCode!=RESULT_OK||uri==null)return
        if(contents==null){Toast.makeText(this,"会话已重建，请重新导出",Toast.LENGTH_LONG).show();return}
        Thread({
            val message=try{
                contentResolver.openOutputStream(uri,"w")?.use{it.write(contents.toByteArray(Charsets.UTF_8))}
                    ?:error("无法打开所选文件")
                "日志已导出为 TXT"
            }catch(e:Exception){"导出失败：${e.message?:e.javaClass.simpleName}"}
            main.post{if(!destroyed)Toast.makeText(this,message,Toast.LENGTH_LONG).show()}
        },"DenialDroid-LogExport").start()
    }
    private fun appendLog(s:String){
        synchronized(logLock){
            if(logQueue.size>=2048){logQueue.removeFirst();logOverflow++}
            logQueue.addLast(s)
            if(!logDrainScheduled){logDrainScheduled=true;main.postDelayed(logDrain,180)}
        }
    }
    private fun drainLogs(){
        if(destroyed)return
        val batch=synchronized(logLock){
            main.removeCallbacks(logDrain)
            val result=ArrayList<String>(logQueue.size+1)
            if(logOverflow>0)result.add("日志暂存溢出：已跳过 $logOverflow 行")
            result.addAll(logQueue);logQueue.clear();logOverflow=0;logDrainScheduled=false
            result
        }
        if(batch.isEmpty())return
        val atBottom=logsDialog.isShowing&&!logScroll.canScrollVertically(1)
        for(s in batch){
            if((s.contains("DenialDroid WSI")||s.contains("DenialDroid GPU SHM"))||s.startsWith("Guest Wayland WSI")||s.startsWith("Guest EGL")||s.startsWith("Guest real render")||s.startsWith("Guest hardware")||
                s.startsWith("Guest acceleration")||s.startsWith("KGSL")||s.startsWith("宿主实际呈现")||
                s.startsWith("来宾 GPU")||s.startsWith("Guest application policy")||s.startsWith("Guest system D-Bus")||s.startsWith("Guest session D-Bus")||s.contains("Denial actual guest GLES")){
                if(gpuDiagnostics.size>=24)gpuDiagnostics.remove(gpuDiagnostics.first())
                gpuDiagnostics.add(s)
                if(s.contains("Denial actual guest GLES raster renderer")){
                    val lower=s.lowercase()
                    guestRendererStatus=when{
                        listOf("llvmpipe","softpipe","lavapipe","swiftshader","software","swrast").any{it in lower}->"软件（实测渲染器）"
                        "turnip" in lower||"adreno" in lower->"GPU（实际合成器）"
                        else->"渲染器已记录"
                    }
                }
            }
            if(s.contains("Host client texture")||s.contains("Host SHM")){
                // Preserve the first few real window pipeline events apart from
                // GPU identity so noisy output cannot erase either evidence.
                if(windowDiagnostics.size<32)windowDiagnostics.add(s)
            }
            log.append(s)
        }
        if(logsDialog.isShowing&&!logRefreshScheduled){
                logRefreshScheduled=true
                main.postDelayed({
                    logRefreshScheduled=false
                    if(!destroyed&&logsDialog.isShowing){
                        transcript.text=allDiagnostics().joinToString("\n")+"\n--- recent log ---\n"+log.recent()
                        if(atBottom)logScroll.post{logScroll.fullScroll(android.view.View.FOCUS_DOWN)}
                    }
                },300)
        }
    }
    private fun update(){
        if(handle!=0L&&!WaylandNative.running(handle))serverError="事件循环已退出"
        val renderer=if(handle!=0L)WaylandNative.renderer(handle) else ""
        if(renderer!=lastRenderer&&renderer.isNotBlank()){
            lastRenderer=renderer
            appendLog("宿主实际呈现："+renderer)
        }
        val summary=when {
            serverError!=null -> "桌面异常 · 查看日志"
            handle==0L -> "准备显示…"
            worker==null -> "桌面已停止"
            guestInputActive -> "Linux 桌面 · $guestRendererStatus"
            else -> "正在启动…"
        }
        if(status.text.toString()!=summary)status.text=summary
        install.isEnabled=handle!=0L&&serverError==null&&worker==null&&fs.ready
        launch.isEnabled=handle!=0L&&serverError==null&&worker==null&&fs.ready
        stop.isEnabled=worker!=null
        ime.isEnabled=handle!=0L&&serverError==null
        immersiveSwitch.isEnabled=worker==null&&surfaceReady&&handle!=0L
        qualityChoice.isEnabled=worker==null
        borderSwitch.isEnabled=worker==null
        scaleChoice.isEnabled=worker==null
        guestGpuChoice.isEnabled=worker==null
        installApps.isEnabled=worker==null&&fs.ready&&handle!=0L&&serverError==null
    }
    override fun surfaceCreated(holder:SurfaceHolder){surfaceReady=true}
    override fun surfaceChanged(holder:SurfaceHolder,format:Int,width:Int,height:Int){
        if(destroyed||width<=0||height<=0||!::logsDialog.isInitialized||!::gpuChoice.isInitialized)return
        surfaceReady=true
        try{
            if(handle==0L){
                handle=WaylandNative.start(File(graphicsDir,"wayland-0").absolutePath)
                check(handle!=0L){"无法绑定私有 Wayland socket"}
                WaylandNative.setSoftware(handle,gpuChoice.selectedItemPosition==1)
                appendLog("真实 Wayland server 已创建，等待实际 Linux 客户端。")
            }
            val render=RenderGeometry.choose(width,height,resources.displayMetrics.density,qualityChoice.selectedItemPosition,scaleChoice.selectedItemPosition)
            geometry=render
            check(WaylandNative.setSurface(handle,holder.surface,width,height,render.width,render.height)){"ANativeWindow 设置失败"}
            appendLog("渲染分辨率：${render.width}×${render.height}（宿主 ${width}×${height}）")
            serverError=null
        }catch(e:Throwable){
            serverError=e.message?:e.javaClass.simpleName;appendLog("启动或显示失败：$serverError")
            if(handle!=0L){WaylandNative.stop(handle);handle=0}
        }
        update()
        if(autoStartPending&&serverError==null&&handle!=0L){
            autoStartPending=false
            main.post {
                if(!destroyed&&worker==null&&surfaceReady){
                    if(File(fs.root,"opt/denialdroid/official-0.7.14/bundle/lib/libapp.so").isFile)launchClient()
                    else controlDialog.show()
                }
            }
        }
    }
    override fun surfaceDestroyed(holder:SurfaceHolder){
        surfaceReady=false
        if(handle!=0L)WaylandNative.setSurface(handle,null,0,0,0,0)
    }
    private fun showIme(){
        display.requestFocus()
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(display,InputMethodManager.SHOW_IMPLICIT)
        appendLog("输入法提交仅送给启用了真实 Wayland text-input-v3 的聚焦应用。simple-shm 不接受文本。")
    }
    private fun sendText(text:String):Boolean{
        if(text.isEmpty())return true
        if(handle==0L)return false
        return try{
            val accepted=WaylandNative.text(handle,text.toByteArray(Charsets.UTF_8))
            if(!accepted)appendLog("文本未排队：客户端未启用聚焦 text-input-v3，或系统不支持。")
            accepted
        }
        catch(e:LinkageError){appendLog("当前构建未启用 text-input-v3");false}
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
        stopRequested=false
        worker=Thread({
            try{runtime.prepare();block()}
            catch(e:Exception){if(stopRequested||e is InterruptedException)appendLog("已停止") else appendLog("失败：${e.message ?: e.javaClass.simpleName}")}
            finally{main.post{worker=null;guestInputActive=false;updateGestureExclusions();update()}}
        },"DenialDroid-WaylandClient").also{it.start()}
        update()
    }
    private fun installClient(){
        work{
            appendLog("安装真实 Denial 0.7.14 ARM64 AOT、软件渲染库与实际 deniald。")
            val rc=runtime.installDenialPreview(::appendLog)
            appendLog("桌面安装退出码 $rc")
        }
    }
    private fun wsiProbeOnMain(arm:Boolean):Int{
        val task=FutureTask<Int>{if(!destroyed&&handle!=0L)WaylandNative.wsiProbe(handle,arm) else -1}
        main.post(task)
        return task.get(4,TimeUnit.SECONDS)
    }
    private fun launchClient(){
        val gpuMode=guestGpuChoice.selectedItemPosition
        val tryGuestGpu=gpuMode!=0
        val density=resources.displayMetrics.density
        val scaleMode=scaleChoice.selectedItemPosition
        val scale120=RenderGeometry.choose(display.width.coerceAtLeast(1),display.height.coerceAtLeast(1),density,qualityChoice.selectedItemPosition,scaleMode).scale120
        val refresh=((display.display?.refreshRate ?:60f)*1000).toInt().coerceIn(1000,500000)
        work{
            val preview=true
            if(preview){
                if(!File(fs.root,"opt/denialdroid/official-0.7.14/bundle/lib/libapp.so").isFile){
                    appendLog("请先安装官方 Denial Shell 候选。");return@work
                }
                runtime.prepareDenialPreview()
                val verified=runtime.run(false,listOf("/bin/sh","/run/denialdroid/install-denial-preview.sh","--verify"),::appendLog)
                if(verified!=0){appendLog("官方 Shell 候选校验未通过，拒绝启动。");return@work}
            }
            check(runtime.ensureUser(::appendLog)){"Debian user 不可用"}
            if(preview){
                val deps=runtime.ensureGraphicsDependencies(::appendLog,tryGuestGpu)
                if(deps!=0)appendLog("图形依赖安装未完成，继续尝试原有软件路径；退出码 $deps")
            }
            // For GTK prefer software Cairo baseline, not a claim that GTK/GPU works.
            val gpuPrefix="/opt/denialdroid/mesa-kgsl-26.1.0"
            val guestGpuEnv=listOf("EGL_PLATFORM=surfaceless","GALLIUM_DRIVER=zink","MESA_LOADER_DRIVER_OVERRIDE=zink",
                "LD_LIBRARY_PATH=/run/denialdroid:$gpuPrefix/lib",
                "VK_DRIVER_FILES=$gpuPrefix/share/vulkan/icd.d/freedreno_icd.armv8.json")
            var guestGpu=false
            guestRendererStatus=if(preview)"软件" else "独立客户端"
            if(preview&&tryGuestGpu){
                guestRendererStatus="GPU 探测中"
                appendLog("真实 Debian Turnip/KGSL + Zink EGL 渲染与像素回读检测；驱动安装在独立目录。")
                val installed=runtime.installGuestGpu(::appendLog)==0
                if(installed&&File(fs.root,"usr/bin/python3").canExecute()){
                    val probe=runtime.run(false,listOf("/usr/bin/env")+guestGpuEnv+
                        listOf("/usr/bin/timeout","20","/usr/bin/python3","/run/denialdroid/guest-gpu-probe.py"),::appendLog,true,graphicsDir)
                    guestGpu=probe==0
                }else if(installed)appendLog("未安装 Python3，无法验证来宾 GPU。请先安装/修复测试应用。")
                guestRendererStatus=if(guestGpu)"GPU 探测通过" else "软件回退"
                if(!guestGpu)appendLog("来宾 GPU 未通过验证，继续 Mesa 软件渲染。")
            }
            // Patched Mesa renders with Zink into ordinary GPU render targets, then
            // maps the actual texture and uses the established Wayland SHM loader.
            // A real GPU EGL window and two actual server pixels are required.
            val wsiEnv="DENIALDROID_GPU_SHM=1"
            var fullGpu=false
            if(preview&&guestGpu&&gpuMode==2&&!stopRequested&&runtime.installWsiDriver(::appendLog)==0){
                appendLog("Guest Wayland WSI: testing actual GPU window -> SHM copy, two real color frames")
                try{
                    var mask=0
                    val arm=wsiProbeOnMain(true)
                    if(arm>=0) {
                        val rc=try{
                            runtime.run(false,listOf("/usr/bin/env")+guestGpuEnv.filterNot{it.startsWith("EGL_PLATFORM=")||it.startsWith("VK_DRIVER_FILES=")||it.startsWith("LD_LIBRARY_PATH=")}+
                                listOf("EGL_PLATFORM=wayland","LD_LIBRARY_PATH=/run/denialdroid:/opt/denialdroid/mesa-gpu-shm1/lib","VK_DRIVER_FILES=/opt/denialdroid/mesa-gpu-shm1/share/vulkan/icd.d/freedreno_icd.armv8.json","DENIALDROID_WSI_TRACE_PROBE=1",wsiEnv,"/usr/bin/timeout","20","/run/denialdroid/gpu-wayland-probe"),::appendLog,true,graphicsDir)
                        }finally{mask=wsiProbeOnMain(false)}
                        fullGpu=rc==0&&mask==3
                        appendLog("Guest Wayland WSI: actual host SHM color sequence mask=$mask (expected 3), client exit=$rc")
                    }
                }catch(e:Exception){
                    appendLog("Guest Wayland WSI: probe error; software application fallback: ${e.message}")
                    try{wsiProbeOnMain(false)}catch(_:Exception){}
                }
                appendLog(if(fullGpu)"Guest Wayland WSI: GPU-to-SHM window probe verified; experimental GPU EGL applications"
                    else "Guest Wayland WSI: not verified; falling back to proven Shell GPU + application software")
            }
            if(stopRequested)return@work
            appendLog("启动真实 Denial Mobile 桌面。")
            appendLog("实际宿主 Surface 缩放：$scale120/120（系统 DPI $density；模式 $scaleMode）")
            val command=
                    listOf("/usr/bin/env","DENIAL_SHELL_PROFILE=mobile","DENIALDROID_HOST_DISPLAY=wayland-0","DENIALDROID_HOST_INTERACTIVE=1",
                        "DENIALDROID_HOST_APP_LAUNCH=1","DENIALDROID_SCALE_120=$scale120",
                        "DENIALDROID_REFRESH_MILLIHZ=$refresh",
                        "DENIALDROID_CLIENT_SOFTWARE=${if(guestGpu && !fullGpu)1 else 0}",
                        "DENIALDROID_CLIENT_WSI=${if(fullGpu)1 else 0}",
                        "LD_LIBRARY_PATH=/run/denialdroid")+
                        (if(guestGpu)guestGpuEnv else listOf("LIBGL_ALWAYS_SOFTWARE=1","EGL_PLATFORM=surfaceless"))+listOf(
                        "/bin/sh","/run/denialdroid/start-guest-session.sh","/run/denialdroid/deniald-preview","--wayland","--no-xwayland","--no-polkit-agent",
                        "--flutter-bundle","/opt/denialdroid/official-0.7.14/bundle")
            setGuestInput(true)
            val rc=runtime.run(false,command,::appendLog,true,graphicsDir)
            appendLog("真实客户端退出码 $rc")
            if(guestGpu&&rc!=0&&!stopRequested&&!Thread.currentThread().isInterrupted){
                guestRendererStatus="软件回退"
                appendLog("来宾 Zink 实验客户端退出，尝试软件回退。")
                val fallback=command.filterNot{it in guestGpuEnv || it==wsiEnv || it.startsWith("DENIALDROID_CLIENT_SOFTWARE=") || it.startsWith("DENIALDROID_CLIENT_WSI=")}.toMutableList()
                fallback.add(1,"DENIALDROID_CLIENT_SOFTWARE=0")
                fallback.addAll(1,listOf("LIBGL_ALWAYS_SOFTWARE=1","EGL_PLATFORM=surfaceless"))
                appendLog("软件回退退出码 "+runtime.run(false,fallback,::appendLog,true,graphicsDir))
            }
        }
    }
    override fun onDestroy(){
        destroyed=true;stopRequested=true;guestInputActive=false;updateGestureExclusions();main.removeCallbacks(monitor);main.removeCallbacks(logDrain)
        if(::controlDialog.isInitialized)controlDialog.dismiss()
        if(::logsDialog.isInitialized)logsDialog.dismiss()
        if(::runtime.isInitialized)runtime.cancel();worker?.interrupt()
        if(handle!=0L){WaylandNative.stop(handle);handle=0}
        try{if(::graphicsDir.isInitialized)RootfsArchive.deleteTree(graphicsDir.toPath())}catch(_:Exception){}
        super.onDestroy()
    }
}

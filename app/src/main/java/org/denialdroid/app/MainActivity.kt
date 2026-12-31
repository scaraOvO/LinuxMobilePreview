package org.denialdroid.app

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.*
import com.termux.terminal.TerminalSession
import com.termux.terminal.TerminalSessionClient
import com.termux.terminal.TerminalColors
import java.util.Properties
import com.termux.view.TerminalView
import com.termux.view.TerminalViewClient
import java.io.InputStream

class MainActivity : Activity(), TerminalSessionClient, TerminalViewClient {
    private lateinit var fs:RootfsManager
    private lateinit var runtime:LinuxRuntime
    private lateinit var status:TextView
    private lateinit var detail:TextView
    private lateinit var progress:ProgressBar
    private lateinit var logView:TextView
    private lateinit var logScroll:ScrollView
    private lateinit var terminal:TerminalView
    private lateinit var startUser:Button
    private lateinit var startRoot:Button
    private lateinit var setup:Button
    private lateinit var check:Button
    private lateinit var select:Button
    private lateinit var stop:Button
    private lateinit var keys:LinearLayout
    private lateinit var graphics:Button
    private var session:TerminalSession?=null
    @Volatile private var worker:Thread?=null
    private val main=Handler(Looper.getMainLooper())
    private val textLog=StringBuilder()
    private var textSize=14
    private var ctrl=false
    private var compatible=false
    @Volatile private var pendingOpenDesktop=false

    private fun dp(v:Int)=(v*resources.displayMetrics.density+0.5f).toInt()
    private fun label(text:String,size:Float,color:Int=Color.rgb(28,42,50)):TextView =
        TextView(this).apply { this.text=text;textSize=size;setTextColor(color);setPadding(dp(4),dp(4),dp(4),dp(4)) }
    private fun button(text:String,action:()->Unit):Button=Button(this).apply { this.text=text;M3Ui.button(this);setOnClickListener{action()} }
    private fun row(vararg items:View):LinearLayout=LinearLayout(this).apply {
        orientation=LinearLayout.HORIZONTAL
        items.forEach { addView(it,LinearLayout.LayoutParams(0,LinearLayout.LayoutParams.WRAP_CONTENT,1f).apply{marginStart=dp(3);marginEnd=dp(3)}) }
    }

    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        try { buildUi() }
        catch(e:RuntimeException){ startupError(e) }
        catch(e:LinkageError){ startupError(e) }
    }

    private fun startupError(error:Throwable) {
        android.util.Log.e("DenialDroid","Startup failed",error)
        val report=error.stackTraceToString()
        val text=TextView(this).apply{
            text="DenialDroid 启动失败\n\nAndroid API ${Build.VERSION.SDK_INT}; ABI ${Build.SUPPORTED_ABIS.joinToString()}\n\n$report"
            setTextColor(Color.rgb(28,42,50));textSize=12f;setTextIsSelectable(true);setPadding(dp(12),dp(12),dp(12),dp(12))
        }
        setContentView(ScrollView(this).apply{addView(text)})
    }

    private fun buildUi() {
        fs=RootfsManager(this); runtime=LinuxRuntime(this,fs)
        compatible=Build.VERSION.SDK_INT>=31 && Build.SUPPORTED_ABIS.contains("arm64-v8a")
        val layout=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            setBackgroundColor(M3Ui.surface);setPadding(dp(16),dp(12),dp(16),dp(6))
        }
        val title=label("Linux Mobile",28f,M3Ui.onSurface).apply{M3Ui.title(this,28f)}
        layout.addView(title)
        layout.addView(label("原生 Linux · Android 宿主",13f,M3Ui.secondary))
        val card=LinearLayout(this).apply{
            orientation=LinearLayout.VERTICAL;setPadding(dp(18),dp(14),dp(18),dp(14));background=M3Ui.shape(this@MainActivity,M3Ui.container,24)
        }
        status=label("初始化…",17f,M3Ui.onSurface);card.addView(status)
        detail=label("Debian ARM64 · 官方 Mobile Shell",13f,M3Ui.secondary);card.addView(detail)
        progress=ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal).apply { max=100;visibility=View.GONE }
        card.addView(progress,LinearLayout.LayoutParams(-1,dp(6)))
        layout.addView(card,LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(8);bottomMargin=dp(10)})
        startUser=button("用户终端"){launch(false)}
        startRoot=button("管理员终端"){launch(true)}
        stop=button("停止 / 取消"){stopWork()}

        setup=button("安装 / 修复环境"){installOrSetup()}
        check=button("实际运行自检"){diagnose()}
        select=button("导入 RootFS"){chooseArchive()}
        graphics=button("一键安装并启动"){
            if(worker==null&&session==null){
                if(fs.ready&&runtime.desktopInstalled()&&runtime.desktopAppsInstalled())openDesktop()
                else installOrSetup()
            }
        }
        M3Ui.button(graphics,true);graphics.textSize=18f
        layout.addView(graphics,LinearLayout.LayoutParams(-1,dp(58)).apply{bottomMargin=dp(8)})
        layout.addView(row(startUser,button("文件交换"){startActivity(Intent(this,SharedFilesActivity::class.java))}))
        layout.addView(row(stop,button("更多设置"){showAdvanced()}))
        keys=row(
            button("Esc"){session?.write("\u001b")},
            button("Ctrl"){ctrl=!ctrl;append(if(ctrl)"Ctrl 已锁定，下次按键生效" else "Ctrl 已释放")},
            button("Tab"){session?.write("\t")},
            button("↑"){session?.write("\u001b[A")},
            button("↓"){session?.write("\u001b[B")},
            button("键盘"){keyboard()}
        ).apply{visibility=View.GONE}
        layout.addView(keys)
        logView=label("Linux 进程输出与安装记录。",12f,Color.rgb(52,67,75)).apply {
            typeface=android.graphics.Typeface.MONOSPACE;setTextIsSelectable(true)
        }
        logScroll=ScrollView(this).apply { isFillViewport=true;addView(logView) }
        layout.addView(logScroll,LinearLayout.LayoutParams(-1,0,1f))
        terminal=object : TerminalView(this@MainActivity,null) {
            override fun updateSize() {
                try { super.updateSize() }
                catch(e:RuntimeException) { mTermSession=null; mEmulator=null; post { append("PTY 初始化失败：${e.message}"); endSession() } }
                catch(e:LinkageError) { mTermSession=null; mEmulator=null; post { append("原生 PTY 库加载失败：${e.message}"); endSession() } }
            }
        }.apply {
            visibility=View.GONE
            setTerminalViewClient(this@MainActivity)
            // TerminalView.setTypeface dereferences mRenderer. setTextSize initializes it.
            setTextSize(dp(textSize))
            setTypeface(android.graphics.Typeface.MONOSPACE)
            setBackgroundColor(M3Ui.terminalBackground)
            TerminalColors.COLOR_SCHEME.updateWith(Properties().apply{
                setProperty("background","#0F171C");setProperty("foreground","#E5EDEA");setProperty("cursor","#90D9BC")
            })
            isFocusableInTouchMode=true
        }
        layout.addView(terminal,LinearLayout.LayoutParams(-1,0,1f))
        setContentView(layout)
        if(!compatible){
            status.text="此版本仅支持 Android 12+ 的 ARM64 设备"
            append("ABI: ${Build.SUPPORTED_ABIS.joinToString()} · Android API ${Build.VERSION.SDK_INT}")
        } else {
            refresh()
            if(!fs.ready) {
                append("首次安装自动下载并校验 Debian 13 ARM64、基础工具和官方 Mobile Shell。安装后进入桌面；可随时取消，或在更多设置中导入根文件系统。")
                main.postDelayed({if(!fs.ready && worker==null && compatible) installOrSetup()},400)
            }
        }
        controls()
    }

    private fun append(message:String) {
        main.post{
            textLog.append(message).append('\n')
            if(textLog.length>40000)textLog.delete(0,textLog.length-35000)
            logView.text=textLog
            if(logScroll.visibility==View.VISIBLE)logScroll.post{logScroll.fullScroll(View.FOCUS_DOWN)}
        }
    }
    private fun refresh() {
        if(!compatible){status.text="仅支持 Android 12+ ARM64";return}
        status.text=when {
            session!=null -> "Linux 真实终端运行中"
            worker!=null -> "正在操作 Linux 环境"
            fs.ready&&runtime.desktopInstalled()&&runtime.desktopAppsInstalled() -> "桌面已就绪"
            fs.ready -> "Debian 已准备 · 待完成桌面安装"
            else -> "准备安装 Linux"
        }
        detail.text="Denial Mobile · Debian 13 ARM64 · 可用存储 ${fs.base.usableSpace/1024/1024} MiB"
        controls()
    }
    private fun controls(){
        val idle=compatible&&worker==null&&session==null
        startUser.isEnabled=idle&&fs.ready
        startRoot.isEnabled=idle&&fs.ready
        setup.isEnabled=idle
        select.isEnabled=idle&&!fs.ready
        check.isEnabled=idle&&fs.ready
        stop.isEnabled=worker!=null||session!=null
        graphics.isEnabled=idle
        graphics.text=if(fs.ready&&runtime.desktopInstalled()&&runtime.desktopAppsInstalled())"启动桌面" else "一键安装并启动"
    }
    private fun work(label:String,block:()->Unit) {
        if(!compatible||worker!=null||session!=null)return
        status.text=label;progress.visibility=View.VISIBLE;progress.isIndeterminate=true
        runtime.beginOperation()
        pendingOpenDesktop=false
        worker=Thread({
            try { block() }
            catch(e:Exception){ append("操作中断或失败：${e.message ?: e.javaClass.simpleName}") }
            finally{
                main.post{
                    worker=null;progress.visibility=View.GONE;refresh()
                    if(pendingOpenDesktop&&!isDestroyed){pendingOpenDesktop=false;openDesktop()}
                }
            }
        },"DenialDroid-Worker").also{it.start()}
        controls()
    }
    private fun openDesktop(){
        if(!fs.ready||worker!=null||session!=null)return
        startActivity(Intent(this,org.denialdroid.app.graphics.GraphicsActivity::class.java))
    }
    private fun installOrSetup(source:InputStream?=null){
        work("正在准备 Linux 桌面"){
            if(!fs.ready)fs.install(source){message,pct->
                main.post{status.text=message;progress.isIndeterminate=false;progress.progress=pct}
            }
            runtime.prepare()
            var indexFresh=false
            main.post{status.text="配置 Debian 基础环境";progress.isIndeterminate=true}
            if(!fs.provisioned){
                val rc=runtime.provision(::append)
                if(rc!=0){append("基础工具安装未完成（退出码 $rc）。已保存 Debian，请点击重试。");return@work}
                indexFresh=true
            }
            main.post{status.text="安装真实 Denial Mobile 桌面"}
            if(!runtime.desktopInstalled()){
                val rc=runtime.installDenialPreview(::append,!indexFresh)
                if(rc!=0){append("桌面安装未完成（退出码 $rc），已保留数据。");return@work}
                indexFresh=true
            }
            main.post{status.text="准备设置、终端及图形依赖"}
            if(!runtime.desktopAppsInstalled()){
                val rc=runtime.installDenialApps(::append,!indexFresh)
                if(rc!=0){append("桌面应用安装未完成（退出码 $rc），请重试。");return@work}
            }
            if(Thread.currentThread().isInterrupted)return@work
            append("Linux 桌面安装完成，即将启动。")
            pendingOpenDesktop=true
        }
    }
    private fun chooseArchive(){
        val i=Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE)
        startActivityForResult(i,100)
    }
    @Deprecated("Legacy callback for Android 12+")
    override fun onActivityResult(requestCode:Int,resultCode:Int,data:Intent?){
        super.onActivityResult(requestCode,resultCode,data)
        if(requestCode==100&&resultCode==RESULT_OK) {
            val uri=data?.data?:return
            try { contentResolver.openInputStream(uri)?.let{installOrSetup(it)} }
            catch(e:Exception){append("无法读取 RootFS：${e.message}")}
        }
    }
    private fun diagnose(){
        work("执行实际 Linux 自检"){
            runtime.prepare()
            append("=== Linux 自检：以下由 PRoot 中实际运行的 Debian 二进制输出 ===")
            val rc=runtime.selfTest(::append)
            append("自检退出码 $rc" + if(rc==0)" · 全部通过" else " · 有未完成项")
        }
    }
    private fun launch(rootMode:Boolean) {
        if(!fs.ready||session!=null||worker!=null)return
        // Run account check outside UI, then initialize genuine PTY.
        work("启动 Linux 终端") {
            runtime.prepare()
            if(!rootMode && !runtime.ensureUser(::append))throw IllegalStateException("无法创建 Debian user；请先打开管理员终端查看")
            val argv=runtime.shell(rootMode)
            val env=runtime.environment()
            main.post {
                try{
                    session=TerminalSession(runtime.proot.absolutePath,fs.base.absolutePath,argv,env,2000,this)
                    terminal.visibility=View.VISIBLE
                    logScroll.visibility=View.GONE
                    keys.visibility=View.VISIBLE
                    terminal.attachSession(session!!)
                    terminal.requestFocus()
                    keyboard()
                    refresh()
                }catch(e:Exception){append("PTY 启动失败：${e.message}");endSession()}
            }
        }
    }
    private fun stopWork(){
        if(worker!=null){pendingOpenDesktop=false;runtime.cancel();worker?.interrupt();append("取消已请求");return}
        session?.let {
            try{it.finishIfRunning()}catch(_:Exception){}
            // onSessionFinished restores the manager screen.
            append("已请求停止真实 Linux 终端")
        }
    }
    private fun endSession(){
        session=null;terminal.mTermSession=null;terminal.mEmulator=null;terminal.visibility=View.GONE;logScroll.visibility=View.VISIBLE;keys.visibility=View.GONE
        refresh()
    }
    private fun keyboard(){
        terminal.requestFocus()
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(terminal,InputMethodManager.SHOW_IMPLICIT)
    }
    private fun showAdvanced(){
        AlertDialog.Builder(this).setTitle("更多设置")
            .setItems(arrayOf("安装或修复环境","导入离线 RootFS","管理员终端","环境自检","关于与日志")){_,which->
                when(which){0->if(setup.isEnabled)installOrSetup();1->if(select.isEnabled)chooseArchive();2->if(startRoot.isEnabled)launch(true);3->if(check.isEnabled)diagnose();4->showInfo()}
            }.setNegativeButton("关闭",null).show()
    }
    private fun showInfo(){
        AlertDialog.Builder(this)
            .setTitle("LinuxMobilePreview 0.4.0")
            .setMessage("非官方移植：真实 Debian 13 ARM64、Denial Mobile Shell。Dev15 真机通过 Adreno 650 GPU 至 Wayland 的双颜色像素验证；部分应用仍存在兼容性问题。\n\nPRoot 并非额外安全沙箱；仅安装可信 Linux 包。\n\n日志可从管理页复制。如网络下载失败，可导入固定 SHA-256 RootFS。")
            .setPositiveButton("复制日志"){_,_->copy(textLog.toString())}
            .setNeutralButton("崩溃诊断"){_,_->showCrashReport()}
            .setNegativeButton("关闭",null).show()
    }
    private fun showCrashReport(){
        val report=CrashReports.summary(this)
        val view=TextView(this).apply{text=report;setTextIsSelectable(true);textSize=12f;setPadding(dp(12),dp(8),dp(12),dp(8))}
        AlertDialog.Builder(this).setTitle("崩溃诊断（仅本机）")
            .setView(ScrollView(this).apply{addView(view)})
            .setPositiveButton("复制"){_,_->copy(report)}
            .setNegativeButton("关闭",null).show()
    }
    private fun copy(text:String) {
        (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("DenialDroid",text))
    }
    override fun onDestroy(){
        worker?.interrupt()
        if(::runtime.isInitialized) runtime.cancel()
        session?.finishIfRunning()
        super.onDestroy()
    }
    // Real terminal callbacks, including touch, Android IME and clipboard.
    override fun onTextChanged(changedSession:TerminalSession){if(session===changedSession)terminal.onScreenUpdated()}
    override fun onTitleChanged(changedSession:TerminalSession){}
    override fun onSessionFinished(finishedSession:TerminalSession){
        if(session===finishedSession){append("Linux 终端退出码：${finishedSession.exitStatus}");endSession()}
    }
    override fun onCopyTextToClipboard(session:TerminalSession,text:String){copy(text)}
    override fun onPasteTextFromClipboard(session:TerminalSession?){
        val clipboard=getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val item=clipboard.primaryClip?.getItemAt(0)?.coerceToText(this)
        if(item!=null)session?.write(item.toString())
    }
    override fun onBell(session:TerminalSession){}
    override fun onColorsChanged(session:TerminalSession){terminal.invalidate()}
    override fun onTerminalCursorStateChange(state:Boolean){terminal.invalidate()}
    override fun setTerminalShellPid(session:TerminalSession,pid:Int){append("PRoot 真实进程 PID $pid")}
    override fun getTerminalCursorStyle():Int?=null
    override fun onScale(scale:Float):Float{
        if(scale>1.1f||scale<0.9f){textSize=(textSize+if(scale>1)1 else -1).coerceIn(8,32);terminal.setTextSize(dp(textSize));return 1f};return scale
    }
    override fun onSingleTapUp(e:MotionEvent){keyboard()}
    override fun shouldBackButtonBeMappedToEscape()=false
    override fun shouldEnforceCharBasedInput()=true
    override fun shouldUseCtrlSpaceWorkaround()=false
    override fun isTerminalViewSelected()=session!=null
    override fun copyModeChanged(copyMode:Boolean){}
    override fun onKeyDown(keyCode:Int,e:KeyEvent,session:TerminalSession?)=false
    override fun onKeyUp(keyCode:Int,e:KeyEvent)=false
    override fun onLongPress(event:MotionEvent)=false
    override fun readControlKey():Boolean{val was=ctrl; ctrl=false;return was}
    override fun readAltKey()=false
    override fun readShiftKey()=false
    override fun readFnKey()=false
    override fun onCodePoint(codePoint:Int,ctrlDown:Boolean,session:TerminalSession?)=false
    override fun onEmulatorSet(){}
    override fun logError(tag:String,message:String){append("$tag: $message")}
    override fun logWarn(tag:String,message:String){append("$tag: $message")}
    override fun logInfo(tag:String,message:String){}
    override fun logDebug(tag:String,message:String){}
    override fun logVerbose(tag:String,message:String){}
    override fun logStackTraceWithMessage(tag:String,message:String,e:Exception){append("$tag: $message · ${e.message}")}
    override fun logStackTrace(tag:String,e:Exception){append("$tag: ${e.message}")}
    override fun hasLogLevelDebug()=false
    override fun hasLogLevelVerbose()=false
}

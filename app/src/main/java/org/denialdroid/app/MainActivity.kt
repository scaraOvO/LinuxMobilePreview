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
import android.view.View
import android.widget.*
import java.io.InputStream

class MainActivity : Activity() {
    private lateinit var fs:RootfsManager
    private lateinit var runtime:LinuxRuntime
    private lateinit var status:TextView
    private lateinit var detail:TextView
    private lateinit var progress:ProgressBar
    private lateinit var startUser:Button
    private lateinit var startRoot:Button
    private lateinit var setup:Button
    private lateinit var check:Button
    private lateinit var select:Button
    private lateinit var stop:Button
    private lateinit var graphics:Button
    @Volatile private var worker:Thread?=null
    private val main=Handler(Looper.getMainLooper())
    private val textLog=StringBuilder()
    private var compatible=false
    @Volatile private var pendingOpenDesktop=false

    private fun dp(v:Int)=(v*resources.displayMetrics.density+0.5f).toInt()
    private fun label(text:String,size:Float,color:Int=Color.rgb(28,42,50)):TextView =
        TextView(this).apply { this.text=text;textSize=size;setTextColor(color);setPadding(dp(4),dp(4),dp(4),dp(4)) }
    private fun button(text:String,action:()->Unit):Button=Button(this).apply { this.text=text;M3Ui.button(this);setOnClickListener{action()} }
    private fun section(title:String)=label(title,13f,M3Ui.secondary).apply {
        typeface=android.graphics.Typeface.create("sans-serif-medium",0);setPadding(dp(2),dp(14),0,dp(8))
    }
    private fun spacing(top:Int=0,bottom:Int=8)=LinearLayout.LayoutParams(-1,-2).apply{
        topMargin=dp(top);bottomMargin=dp(bottom)
    }
    private fun tile(title:String,subtitle:String,action:()->Unit):Button=button("$title\n$subtitle",action).apply{
        M3Ui.tile(this);gravity=android.view.Gravity.CENTER_VERTICAL or android.view.Gravity.START
        val display=android.text.SpannableString("$title\n$subtitle")
        display.setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD),0,title.length,android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        display.setSpan(android.text.style.RelativeSizeSpan(.86f),title.length+1,display.length,android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        text=display
    }
    private fun row(vararg items:View)=LinearLayout(this).apply{
        orientation=LinearLayout.HORIZONTAL
        items.forEachIndexed { i,v -> addView(v,LinearLayout.LayoutParams(0,dp(82),1f).apply{
            if(i>0)marginStart=dp(10)
        }) }
    }
    override fun onResume(){super.onResume();if(::fs.isInitialized&&::graphics.isInitialized)refresh()}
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
            setBackgroundColor(M3Ui.surface);setPadding(dp(20),dp(20),dp(20),dp(24))
        }
        val brand=label("LINUX MOBILE  /  0.4.1",12f,M3Ui.primary).apply{
            letterSpacing=.11f;typeface=android.graphics.Typeface.create("sans-serif-medium",0)
        }
        layout.addView(brand)
        val title=label("你的移动工作台",30f,M3Ui.onSurface).apply{M3Ui.title(this,30f);setPadding(0,dp(5),0,dp(2))}
        layout.addView(title)
        layout.addView(label("在 Android 上运行真正的 Linux",14f,M3Ui.secondary).apply{setPadding(0,0,0,dp(16))})
        val card=LinearLayout(this).apply{
            orientation=LinearLayout.VERTICAL;setPadding(dp(20),dp(20),dp(20),dp(18))
            background=M3Ui.shape(this@MainActivity,M3Ui.container,30)
        }
        card.addView(label("DEBIAN · ARM64",12f,M3Ui.primary).apply{letterSpacing=.08f})
        status=label("初始化…",22f,M3Ui.onSurface).apply{M3Ui.title(this,22f)}
        card.addView(status)
        detail=label("Debian ARM64 · 官方 Mobile Shell",13f,M3Ui.secondary);card.addView(detail)
        progress=ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal).apply { max=100;visibility=View.GONE }
        card.addView(progress,LinearLayout.LayoutParams(-1,dp(5)).apply{topMargin=dp(6)})
        graphics=button("一键安装并启动"){
            if(worker==null){
                if(org.denialdroid.app.graphics.GraphicsActivity.isOpen||(fs.ready&&runtime.desktopInstalled()&&runtime.desktopAppsInstalled()))openDesktop()
                else installOrSetup()
            }
        }
        M3Ui.button(graphics,true);graphics.textSize=16f
        card.addView(graphics,LinearLayout.LayoutParams(-1,dp(54)).apply{topMargin=dp(14)})
        layout.addView(card,spacing(0,8))
        layout.addView(section("工作区"))
        startUser=tile("用户终端","Linux shell"){launch(false)}
        startRoot=tile("管理员终端","Debian root"){launch(true)}
        layout.addView(row(startUser,startRoot),LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=dp(10)})
        layout.addView(row(tile("文件管理器","Android ↔ Linux"){startActivity(Intent(this,SharedFilesActivity::class.java))},
            tile("环境设置","安装与维护"){showAdvanced()}))
        layout.addView(section("管理"))
        setup=button("安装 / 修复环境"){installOrSetup()}
        check=button("实际运行自检"){diagnose()}
        select=button("导入 RootFS"){chooseArchive()}
        stop=button("取消当前操作"){stopWork()}
        val logs=button("运行与安装日志"){showLogs()}
        M3Ui.button(logs,compact=true)
        layout.addView(logs,spacing(0,10))
        layout.addView(stop,spacing(0,8))
        layout.addView(label("Linux Mobile Preview · 非官方移植",12f,M3Ui.secondary).apply{gravity=android.view.Gravity.CENTER;setPadding(0,dp(12),0,dp(4))})
        setContentView(ScrollView(this).apply{isFillViewport=true;setBackgroundColor(M3Ui.surface);addView(layout)})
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
            if(logDialog?.isShowing==true){logText?.text=textLog;logPane?.post{logPane?.fullScroll(View.FOCUS_DOWN)}}
        }
    }
    private fun refresh() {
        if(!compatible){status.text="仅支持 Android 12+ ARM64";return}
        status.text=when {
            worker!=null -> "正在操作 Linux 环境"
            org.denialdroid.app.graphics.GraphicsActivity.isOpen -> "桌面会话已打开"
            fs.ready&&runtime.desktopInstalled()&&runtime.desktopAppsInstalled() -> "桌面已就绪"
            fs.ready -> "Debian 已准备 · 待完成桌面安装"
            else -> "准备安装 Linux"
        }
        detail.text="Denial Mobile · 可用存储 ${String.format(java.util.Locale.US,"%.1f",fs.base.usableSpace/1073741824.0)} GB"
        controls()
    }
    private fun controls(){
        val idle=compatible&&worker==null
        startUser.isEnabled=idle&&fs.ready
        startRoot.isEnabled=idle&&fs.ready
        setup.isEnabled=idle&&!org.denialdroid.app.graphics.GraphicsActivity.isOpen
        select.isEnabled=idle&&!fs.ready
        check.isEnabled=idle&&fs.ready&&!org.denialdroid.app.graphics.GraphicsActivity.isOpen
        stop.isEnabled=worker!=null
        stop.visibility=if(worker!=null)View.VISIBLE else View.GONE
        graphics.isEnabled=idle
        graphics.text=if(org.denialdroid.app.graphics.GraphicsActivity.isOpen)"返回桌面" else if(fs.ready&&runtime.desktopInstalled()&&runtime.desktopAppsInstalled())"启动桌面" else "一键安装并启动"
    }
    private fun work(label:String,block:()->Unit) {
        if(!compatible||worker!=null)return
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
        if(!fs.ready||worker!=null)return
        startActivity(Intent(this,org.denialdroid.app.graphics.GraphicsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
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
        if(!fs.ready||worker!=null)return
        startActivity(TerminalActivity.intent(this,rootMode))
    }
    private fun stopWork(){
        if(worker!=null){pendingOpenDesktop=false;runtime.cancel();worker?.interrupt();append("取消已请求")}
    }
    private var logDialog:AlertDialog?=null
    private var logText:TextView?=null
    private var logPane:ScrollView?=null
    private fun showLogs(){
        val t=TextView(this).apply{setPadding(dp(16),dp(10),dp(16),dp(10));setTextColor(M3Ui.onSurface);typeface=android.graphics.Typeface.MONOSPACE;textSize=12f;setTextIsSelectable(true);text=textLog.ifEmpty{"暂无安装日志"}}
        val pane=ScrollView(this).apply{addView(t)}
        logText=t;logPane=pane
        logDialog=AlertDialog.Builder(this).setTitle("运行与安装日志")
            .setView(pane).setPositiveButton("关闭",null)
            .setNeutralButton("复制"){_,_->copy(textLog.toString())}.create()
        logDialog?.show()
        pane.post{pane.fullScroll(View.FOCUS_DOWN)}
    }
    private fun showAdvanced(){
        AlertDialog.Builder(this).setTitle("更多设置")
            .setItems(arrayOf("安装或修复环境","导入离线 RootFS","管理员终端","环境自检","关于与日志")){_,which->
                when(which){0->if(setup.isEnabled)installOrSetup();1->if(select.isEnabled)chooseArchive();2->if(startRoot.isEnabled)launch(true);3->if(check.isEnabled)diagnose();4->showInfo()}
            }.setNegativeButton("关闭",null).show()
    }
    private fun showInfo(){
        AlertDialog.Builder(this)
            .setTitle("LinuxMobilePreview 0.4.1")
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
        logDialog?.dismiss()
        super.onDestroy()
    }
}

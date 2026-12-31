package org.denialdroid.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.termux.terminal.TerminalSession
import com.termux.terminal.TerminalSessionClient
import java.io.File
import java.util.concurrent.Executors

/** App-process-scoped PTYs. Neither a TerminalActivity nor its listener owns the
 * graphical session or the desktop's LinuxRuntime/CommandSupervisor. All slot
 * transitions, Termux calls and listener callbacks happen on the main thread. */
internal object TerminalSessions {
    enum class State { IDLE, PREPARING, READY, RUNNING, STOPPING, EXITED, FAILED }
    interface Listener {
        fun changed()
        fun screenChanged()
        fun copy(text:String)
        fun paste():String?
    }

    private val handler=Handler(Looper.getMainLooper())
    // Serializes the initial guest account verification for simultaneous openings;
    // live PTYs are independent native processes, not tasks on this executor.
    private val preparer=Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable,"LinuxMobile-TerminalPrepare").apply { isDaemon=true }
    }
    val user=Slot(false)
    val admin=Slot(true)
    fun slot(rootMode:Boolean)=if(rootMode)admin else user

    class Slot(private val rootMode:Boolean):TerminalSessionClient {
        var state=State.IDLE;private set
        var session:TerminalSession?=null;private set
        var status="尚未启动";private set
        var transcript="";private set
        private val launchGate=TerminalLaunchGate()
        private var listener:Listener?=null

        fun attach(owner:Listener){listener=owner;owner.changed()}
        fun detach(owner:Listener){if(listener===owner)listener=null}
        private fun change(newState:State,message:String){
            state=newState;status=message;listener?.changed()
        }
        fun start(context:Context){
            check(Looper.myLooper()==Looper.getMainLooper())
            if(state !in setOf(State.IDLE,State.EXITED,State.FAILED))return
            val token=launchGate.begin()
            val app=context.applicationContext
            transcript=""
            change(State.PREPARING,"正在准备独立 Linux PTY…")
            preparer.execute{
                try{
                    val fs=RootfsManager(app)
                    val runtime=LinuxRuntime(app,fs)
                    check(fs.ready){"请先安装 Debian"}
                    check(runtime.proot.isFile&&runtime.proot.canExecute()){"PRoot 不可执行"}
                    check(File(app.applicationInfo.nativeLibraryDir,"libproot_loader.so").canExecute()){"PRoot loader 不可执行"}
                    // Do not call prepare(), provision(), cancel() on the desktop runtime:
                    // shell startup only needs the existing rootfs, account and native loader.
                    if(!rootMode){
                        runtime.beginOperation()
                        check(runtime.ensureUser { Log.i("LinuxTerminal","user verification: "+it.take(300)) }){"Debian user 未准备好"}
                    }
                    val argv=runtime.shell(rootMode)
                    val env=runtime.environment()
                    handler.post {
                        if(!launchGate.accepts(token)||state!=State.PREPARING)return@post
                        try{
                            session=TerminalSession(runtime.proot.absolutePath,fs.base.absolutePath,argv,env,2000,this)
                            change(State.READY,"等待终端窗口尺寸…")
                        }catch(e:Exception){fail(null,e)}
                        catch(e:LinkageError){fail(null,e)}
                    }
                }catch(e:Exception){handler.post{if(launchGate.accepts(token)&&state==State.PREPARING)fail(null,e)}}
                catch(e:LinkageError){handler.post{if(launchGate.accepts(token)&&state==State.PREPARING)fail(null,e)}}
            }
        }

        /** TerminalSession.isRunning() returns true even when not started (pid=0).
         * Never send SIGKILL for pid 0: that means the Android process group. */
        fun stop(){
            check(Looper.myLooper()==Looper.getMainLooper())
            when(state){
                State.PREPARING,State.READY -> {
                    launchGate.cancel();session=null;change(State.EXITED,"已取消终端启动")
                }
                State.RUNNING -> session?.let{
                    if(TerminalLaunchGate.canSignal(it.pid,it.isRunning)){
                        change(State.STOPPING,"正在停止当前终端…")
                        try{it.finishIfRunning()}catch(e:RuntimeException){
                            change(State.RUNNING,"停止失败：${e.message.orEmpty()}")
                        }
                    }
                }
                else -> Unit
            }
        }

        fun fail(expected:TerminalSession?,error:Throwable){
            if(expected!=null&&expected!==session)return
            Log.e("LinuxTerminal","PTY initialization/update failed",error)
            val s=session
            // Only the positive PID owned by this specific PTY may be killed.
            if(s!=null&&TerminalLaunchGate.canSignal(s.pid,s.isRunning)){
                change(State.STOPPING,"PTY 失败，正在停止当前终端")
                try{s.finishIfRunning()}catch(_:RuntimeException){}
            }else{
                launchGate.cancel();session=null;change(State.FAILED,"PTY 启动失败：${error.message ?: error.javaClass.simpleName}")
            }
        }
        override fun onTextChanged(changedSession:TerminalSession){if(session===changedSession)listener?.screenChanged()}
        override fun onTitleChanged(changedSession:TerminalSession){}
        override fun onSessionFinished(finishedSession:TerminalSession){
            if(session!==finishedSession)return
            transcript=try{finishedSession.emulator?.screen?.transcriptText.orEmpty().takeLast(100_000)}catch(_:RuntimeException){""}
            session=null
            change(State.EXITED,"Linux 终端已退出 · 退出码 ${finishedSession.exitStatus}")
        }
        override fun onCopyTextToClipboard(session:TerminalSession,text:String){if(this.session===session)listener?.copy(text)}
        override fun onPasteTextFromClipboard(session:TerminalSession?){
            if(this.session===session&&session!=null)listener?.paste()?.let{session.write(it)}
        }
        override fun onBell(session:TerminalSession){}
        override fun onColorsChanged(session:TerminalSession){if(this.session===session)listener?.screenChanged()}
        override fun onTerminalCursorStateChange(state:Boolean){listener?.screenChanged()}
        override fun setTerminalShellPid(session:TerminalSession,pid:Int){
            if(this.session===session&&pid>0){
                // updateSize() calls this synchronously before TerminalView has
                // installed its emulator; avoid re-entrant attachment here.
                state=State.RUNNING;status="运行中 · PID $pid"
                handler.post { if(this.session===session)listener?.changed() }
            }
        }
        override fun getTerminalCursorStyle():Int?=null
        override fun logError(tag:String,message:String){Log.e(tag,message)}
        override fun logWarn(tag:String,message:String){Log.w(tag,message)}
        override fun logInfo(tag:String,message:String){}
        override fun logDebug(tag:String,message:String){}
        override fun logVerbose(tag:String,message:String){}
        override fun logStackTraceWithMessage(tag:String,message:String,e:Exception){Log.e(tag,message,e)}
        override fun logStackTrace(tag:String,e:Exception){Log.e(tag,"Terminal",e)}
        override fun hasLogLevelDebug()=false
        override fun hasLogLevelVerbose()=false
    }
}

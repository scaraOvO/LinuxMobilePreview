package org.denialdroid.app

import android.app.ActivityManager
import android.app.Application
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.util.AtomicFile
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Private best-effort Java crash diagnostics. Always delegate fatal handling
 * to Android's original handler, never pretend to recover from a fatal error. */
class PreviewApplication:Application() {
    override fun onCreate(){
        super.onCreate()
        val previous=Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread,error ->
            CrashReports.record(this,"Uncaught Java exception on "+thread.name,error)
            if(previous!=null)previous.uncaughtException(thread,error)
            else { android.os.Process.killProcess(android.os.Process.myPid()); kotlin.system.exitProcess(10) }
        }
    }
}

internal object CrashReports {
    private fun file(context:Context)=File(context.filesDir,"preview-last-java-crash.txt")
    @Synchronized fun record(context:Context,where:String,error:Throwable){
        try {
            val report="Linux Mobile Preview\n"+Date()+"\nAndroid API "+Build.VERSION.SDK_INT+
                " · ABI "+Build.SUPPORTED_ABIS.joinToString()+"\n"+where+"\n"+error.stackTraceToString()
            val atomic=AtomicFile(file(context))
            val out=atomic.startWrite()
            try {
                out.write(report.take(128*1024).toByteArray(Charsets.UTF_8))
                atomic.finishWrite(out)
            }catch(e:Exception){atomic.failWrite(out)}
        }catch(_:Throwable){ /* never impede Android's crash handler */ }
    }
    fun summary(context:Context):String=buildString {
        append("=== 最近 Java 异常 ===\n")
        try { val f=file(context); if(f.isFile)append(f.readText().take(128*1024)) else append("尚无本版本捕获的 Java 异常。") }
        catch(_:Exception){append("无法读取本地异常记录。")}
        append("\n\n=== Android 自身进程退出记录（含更早版本，若系统保留）===\n")
        try {
            val manager=context.getSystemService(ActivityManager::class.java)
            val fmt=SimpleDateFormat("yyyy-MM-dd HH:mm:ss",Locale.US)
            val exits=manager.getHistoricalProcessExitReasons(context.packageName,0,8)
            if(exits.isEmpty())append("系统没有历史记录。\n")
            for(e in exits){
                val name=when(e.reason){
                    ApplicationExitInfo.REASON_CRASH->"JAVA_CRASH"
                    ApplicationExitInfo.REASON_CRASH_NATIVE->"NATIVE_CRASH"
                    ApplicationExitInfo.REASON_ANR->"ANR"
                    ApplicationExitInfo.REASON_LOW_MEMORY->"LOW_MEMORY"
                    ApplicationExitInfo.REASON_USER_REQUESTED->"USER_REQUESTED"
                    else->"REASON_${e.reason}"
                }
                append(fmt.format(Date(e.timestamp))).append(' ').append(name)
                    .append(" status=").append(e.status).append(" ").append(e.description.orEmpty().take(2000)).append('\n')
            }
        }catch(e:Exception){append("历史退出信息不可用：").append(e.message.orEmpty()).append('\n')}
    }
}

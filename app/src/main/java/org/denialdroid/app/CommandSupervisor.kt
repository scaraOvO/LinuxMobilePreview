package org.denialdroid.app

import java.util.concurrent.TimeUnit

/** Single-owner process lifecycle, including cancellation before/while start.
 * Waiting for the actual process is independent of a descendant holding stdout. */
internal class CommandSupervisor {
    private val lock=Any()
    private var active:Process?=null
    private var cancelled=false
    fun begin(){
        synchronized(lock){check(active==null){"上一次 Linux 进程尚未退出"};cancelled=false}
    }
    fun run(launchProcess:()->Process,emit:(String)->Unit):Int{
        val process=synchronized(lock){
            if(cancelled||Thread.currentThread().isInterrupted)throw InterruptedException("已取消")
            check(active==null){"Linux 命令正在执行"}
            launchProcess().also{active=it}
        }
        val reader=Thread({
            try { process.inputStream.bufferedReader().useLines{lines->lines.forEach(emit)} }
            catch(_:java.io.IOException){}
        },"LinuxMobile-Output").apply{isDaemon=true;this.start()}
        try {
            return process.waitFor()
        } finally {
            if(process.isAlive)terminate(process,0)
            try{reader.join(750)}catch(_:InterruptedException){Thread.currentThread().interrupt()}
            // A descendant can retain an inherited pipe even after parent exits.
            // Never wait indefinitely on a reader or close it on the UI thread.
            if(reader.isAlive)Thread({try{process.inputStream.close()}catch(_:Exception){}},"LinuxMobile-OutputClose").apply{isDaemon=true;this.start()}
            synchronized(lock){if(active===process)active=null}
        }
    }
    fun cancel(graceMillis:Long=0){
        val process=synchronized(lock){cancelled=true;active}?:return
        Thread({terminate(process,graceMillis)},"LinuxMobile-Stop").apply{isDaemon=true;this.start()}
    }
    private fun terminate(process:Process,graceMillis:Long){
        try{
            if(graceMillis>0&&process.waitFor(graceMillis,TimeUnit.MILLISECONDS))return
            if(!process.isAlive)return
            process.destroy()
            if(!process.waitFor(1500,TimeUnit.MILLISECONDS)){
                process.destroyForcibly()
                process.waitFor(1500,TimeUnit.MILLISECONDS)
            }
        }catch(_:InterruptedException){process.destroyForcibly();Thread.currentThread().interrupt()}
    }
}

package org.denialdroid.app

/** Main-thread-only gate scoped to one terminal mode, never to the desktop.
 * Rejects stale async preparation completions after cancel/restart. */
internal class TerminalLaunchGate {
    private var generation=0L
    fun begin():Long=++generation
    fun cancel(){++generation}
    fun accepts(token:Long)=generation==token

    companion object {
        /** PID 0 is unstarted in Termux and signals the whole process group.
         * Negative PIDs also cannot be safe targets for a per-terminal stop. */
        fun canSignal(pid:Int,running:Boolean)=pid>0&&running
    }
}

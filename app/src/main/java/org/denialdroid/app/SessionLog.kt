package org.denialdroid.app

/** Main-thread-owned bounded session transcript. Export snapshots are immutable
 * and write on a separate worker. Chunk trimming avoids O(n) on every line. */
internal class SessionLog(private val limit:Int=2*1024*1024, private val recentLimit:Int=64000) {
    init { require(limit>0 && recentLimit>0) }
    private val content=StringBuilder()
    private var dropped=0L
    fun append(line:String) {
        content.append(line).append('\n')
        if(content.length>limit) {
            val target=(content.length-limit+limit/8).coerceAtMost(content.length)
            val end=content.indexOf("\n",target).let { if(it<0)content.length else it+1 }
            dropped+=end
            content.delete(0,end)
        }
    }
    fun recent():String=content.substring((content.length-recentLimit).coerceAtLeast(0))
    fun export(diagnostics:Collection<String>):String=buildString {
        append("Linux Mobile Preview — session log (UTF-8)\n")
        if(diagnostics.isNotEmpty()) {
            append("--- diagnostics ---\n")
            diagnostics.forEach { append(it).append('\n') }
        }
        append("--- session transcript ---\n")
        if(dropped>0)append("[Earlier transcript truncated: ").append(dropped).append(" UTF-16 characters]\n")
        append(content)
    }
}

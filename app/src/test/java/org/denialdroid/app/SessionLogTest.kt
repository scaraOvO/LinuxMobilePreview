package org.denialdroid.app
import org.junit.Assert.*
import org.junit.Test
class SessionLogTest {
    @Test fun exportRetainsEarlierLinesAndUtf8(){
        val log=SessionLog(256,14)
        log.append("第一行，真实 GPU");log.append("更晚的诊断日志");log.append("last")
        val result=log.export(listOf("Adreno 650"))
        assertTrue(result.contains("第一行，真实 GPU"))
        assertTrue(result.contains("更晚的诊断日志"))
        assertTrue(result.contains("Adreno 650"))
        assertFalse(log.recent().contains("第一行"))
        assertEquals(result,String(result.toByteArray(Charsets.UTF_8),Charsets.UTF_8))
    }
    @Test fun overflowIsExplicitAndKeepsRecent(){
        val log=SessionLog(70,30)
        repeat(15){log.append("test line $it")}
        val text=log.export(emptyList())
        assertTrue(text.contains("Earlier transcript truncated"))
        assertTrue(text.contains("test line 14"))
        assertFalse(text.contains("test line 0\n"))
        assertTrue(log.recent().length<=30)
    }
    @Test fun immutableExportSnapshot(){
        val log=SessionLog()
        log.append("first")
        val snapshot=log.export(emptyList())
        log.append("later")
        assertFalse(snapshot.contains("later"))
    }
}

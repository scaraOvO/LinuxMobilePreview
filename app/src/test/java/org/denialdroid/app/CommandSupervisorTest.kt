package org.denialdroid.app

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class CommandSupervisorTest {
    @Test fun cancelBeforeStartPreventsNewProcess(){
        val s=CommandSupervisor();s.begin();s.cancel()
        var launched=false
        try{s.run({launched=true;ProcessBuilder("true").start()},{}) ; fail("expected cancellation")}
        catch(_:InterruptedException){}
        assertFalse(launched)
        s.begin();assertEquals(0,s.run({ProcessBuilder("true").start()},{}))
    }
    @Test fun cancelRunningProcessReturnsAndAllowsNextOperation(){
        val s=CommandSupervisor();s.begin()
        val ready=CountDownLatch(1)
        val finished=CountDownLatch(1)
        val t=Thread{
            try{s.run({ProcessBuilder("sh","-c","echo READY; exec sleep 60").start()},{if(it=="READY")ready.countDown()})}
            finally{finished.countDown()}
        };t.isDaemon=true;t.start()
        assertTrue(ready.await(2,TimeUnit.SECONDS))
        s.cancel()
        assertTrue(finished.await(6,TimeUnit.SECONDS))
        s.begin();assertEquals(0,s.run({ProcessBuilder("true").start()},{}))
    }
}

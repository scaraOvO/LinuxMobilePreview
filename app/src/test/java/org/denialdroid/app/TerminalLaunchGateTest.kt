package org.denialdroid.app

import org.junit.Assert.*
import org.junit.Test

class TerminalLaunchGateTest {
    @Test fun cancellingUserLaunchDoesNotInvalidateAdministratorLaunch(){
        val user=TerminalLaunchGate()
        val administrator=TerminalLaunchGate()
        val userStart=user.begin()
        val administratorStart=administrator.begin()
        user.cancel()
        assertFalse(user.accepts(userStart))
        assertTrue(administrator.accepts(administratorStart))
        val nextUserStart=user.begin()
        assertFalse(user.accepts(userStart))
        assertTrue(user.accepts(nextUserStart))
        assertTrue(administrator.accepts(administratorStart))
    }
    @Test fun restartingRejectsPreviousQueuedCompletion(){
        val gate=TerminalLaunchGate()
        val stale=gate.begin()
        val next=gate.begin()
        assertFalse(gate.accepts(stale))
        assertTrue(gate.accepts(next))
    }
    @Test fun cannotSignalUnstartedFinishedOrProcessGroupPid(){
        assertFalse(TerminalLaunchGate.canSignal(0,true))
        assertFalse(TerminalLaunchGate.canSignal(-1,true))
        assertFalse(TerminalLaunchGate.canSignal(-123,true))
        assertFalse(TerminalLaunchGate.canSignal(123,false))
        assertTrue(TerminalLaunchGate.canSignal(123,true))
    }
}

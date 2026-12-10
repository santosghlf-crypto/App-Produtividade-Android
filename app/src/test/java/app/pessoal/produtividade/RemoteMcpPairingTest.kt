package app.pessoal.produtividade

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RemoteMcpPairingTest {
    private fun session()=RemoteMcpService.Companion.Session(RemoteMcpIdentity.Identity("test-room","test-device"),false)

    @Test fun onlyConfirmedCurrentCodeIsCopyable(){
        val s=session()
        assertNull(s.currentPairingCode(100))
        s.confirmedPair=RemoteMcpService.Companion.Session.ConfirmedPair("test-old",200)
        assertEquals("test-old",s.currentPairingCode(100))
        s.renewPair.set(true)
        assertNull(s.currentPairingCode(100))
        s.confirmedPair=null
        s.renewPair.set(false)
        s.pair="test-new"
        assertNull(s.currentPairingCode(100))
        s.confirmedPair=RemoteMcpService.Companion.Session.ConfirmedPair("test-new",300)
        assertEquals("test-new",s.currentPairingCode(299))
        assertNull(s.currentPairingCode(300))
    }

    @Test fun inactivePairedOrRevokingSessionCannotCopy(){
        val s=session()
        s.confirmedPair=RemoteMcpService.Companion.Session.ConfirmedPair("test",200)
        s.paired=true
        assertNull(s.currentPairingCode(100))
        s.paired=false
        s.revoke.set(true)
        assertNull(s.currentPairingCode(100))
        s.revoke.set(false)
        s.active.set(false)
        assertNull(s.currentPairingCode(100))
    }
}

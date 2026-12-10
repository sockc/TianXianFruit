package com.tianxian.fruit.sync

import com.tianxian.fruit.sync.SharedBusinessVisibilityQueuePolicy.Decision
import org.junit.Assert.*
import org.junit.Test

class SharedBusinessVisibilityQueuePolicyTest {
    private fun own(rev:Long=3,enabled:Boolean=false,serverDay:String="2026-12-10",recordPresent:Boolean=true)=
        SharedBusinessVisibilityPolicy.OwnState("book","2026-12-10",serverDay,false,false,2,"2026-12-11",
            if(recordPresent) listOf(SharedBusinessVisibilityPolicy.RecordState("record",5,enabled,rev)) else emptyList())
    private val original=VisibilityIntent("book","2026-12-10","record",true,3)

    @Test fun exactIntentSurvivesRestart() {
        assertEquals(original,VisibilityIntent.read(original.json()))
        assertEquals(Decision.SEND,SharedBusinessVisibilityQueuePolicy.decide(original,own()))
    }
    @Test fun unknownNetworkOutcomeIsConfirmedOnlyByReadback() {
        assertEquals(Decision.CONFIRMED,SharedBusinessVisibilityQueuePolicy.decide(original,own(4,true)))
        assertEquals(Decision.CONFLICT,SharedBusinessVisibilityQueuePolicy.decide(original,own(4,false)))
        assertEquals(Decision.CONFLICT,SharedBusinessVisibilityQueuePolicy.decide(original,own(2,true)))
    }
    @Test fun removalAndDifferentIdentityNeverReapply() {
        assertEquals(Decision.CONFLICT,SharedBusinessVisibilityQueuePolicy.decide(original,own(recordPresent=false)))
        assertEquals(Decision.CONFLICT,SharedBusinessVisibilityQueuePolicy.decide(original,own().copy(book="other")))
        assertEquals(Decision.CONFLICT,SharedBusinessVisibilityQueuePolicy.decide(original,own().copy(day="2026-12-09")))
    }
    @Test fun delayedDefaultCannotSilentlyMoveEffectiveDay() {
        val intent=VisibilityIntent("book","2026-12-10",null,true,2)
        assertEquals(Decision.SEND,SharedBusinessVisibilityQueuePolicy.decide(intent,own()))
        assertEquals(Decision.CONFLICT,SharedBusinessVisibilityQueuePolicy.decide(intent,own(serverDay="2026-12-11")))
        assertEquals(Decision.CONFIRMED,SharedBusinessVisibilityQueuePolicy.decide(intent,own(serverDay="2026-12-11").copy(defaultEnabled=true,defaultRevision=3)))
    }
    @Test fun closeUsesSameConflictFenceAndZeroRevision() {
        val close=original.copy(enabled=false)
        assertEquals(Decision.SEND,SharedBusinessVisibilityQueuePolicy.decide(close,own(3,true)))
        assertEquals(Decision.CONFIRMED,SharedBusinessVisibilityQueuePolicy.decide(close,own(4,false)))
        assertEquals(Decision.CONFLICT,SharedBusinessVisibilityQueuePolicy.decide(close,own(4,true)))
        val first=original.copy(expectedRevision=0)
        assertEquals(Decision.SEND,SharedBusinessVisibilityQueuePolicy.decide(first,own(0,false)))
    }
}

package com.tianxian.fruit.sync
import org.junit.Assert.*
import org.junit.Test
class SharedBusinessConflictReasonTest {
    @Test fun knownReasonsAreDistinguished(){
        assertNotNull(sharedBusinessConflictReason("Pure shared baseline invalid"))
        assertNotEquals(sharedBusinessConflictReason("Current business day only"),sharedBusinessConflictReason("Own business evidence unsupported"))
    }
    @Test fun unreviewedDetailIsNotExposed(){
        assertNull(sharedBusinessConflictReason("secret customer payload"))
        assertNull(sharedBusinessConflictReason(""))
    }
}

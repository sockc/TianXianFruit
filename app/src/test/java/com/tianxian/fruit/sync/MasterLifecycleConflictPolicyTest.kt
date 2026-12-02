package com.tianxian.fruit.sync

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MasterLifecycleConflictPolicyTest {
    @Test fun onlyExactMasterIdentityEntersManualReview() {
        val code = "MASTER_LIFECYCLE_CONFLICT"
        assertTrue(MasterLifecycleConflictPolicy.matches(code, "fruit", "f1", 5, 4, true))
        assertTrue(MasterLifecycleConflictPolicy.matches(code, "store", "s1", 2, 3, true))
        assertFalse(MasterLifecycleConflictPolicy.matches(code, "purchase_item", "f1", 5, 4, true))
        assertFalse(MasterLifecycleConflictPolicy.matches(code, "fruit", "f1", 5, 4, false))
        assertFalse(MasterLifecycleConflictPolicy.matches("OTHER", "fruit", "f1", 5, 4, true))
        assertFalse(MasterLifecycleConflictPolicy.matches(code, "fruit", "", 5, 4, true))
        assertFalse(MasterLifecycleConflictPolicy.matches(code, "fruit", "f1", 0, 4, true))
        assertFalse(MasterLifecycleConflictPolicy.matches(code, "fruit", "f1", 5, 0, true))
    }
}

package com.tianxian.fruit.sync

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScopedPurchaseOwnerUiPolicyTest {
    @Test fun normalAccountOwnerCanSeeInvitationControlWhenCloudEnabled() {
        // No iOS_TEST_ naming or new test account is required.
        assertTrue(ScopedPurchaseOwnerUiPolicy.mayOfferInvites(true, "OWNER"))
    }

    @Test fun ordinaryMemberAndRevokedAccountCannotInitiateCrossBookInvite() {
        for (role in listOf("EDITOR", "VIEWER", "REVOKED", "", "owner")) {
            assertFalse(ScopedPurchaseOwnerUiPolicy.mayOfferInvites(true, role))
        }
        assertFalse(ScopedPurchaseOwnerUiPolicy.mayOfferInvites(false, "OWNER"))
    }
}

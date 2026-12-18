"""Date-independent invitation notifications, native decision and settings contracts."""
from pathlib import Path
import unittest
JAVA=Path(__file__).resolve().parents[1]/"app/src/main/java/com/tianxian/fruit"
UI=JAVA/"ui"
class InvitationNoticeTest(unittest.TestCase):
    def test_after_date_headers_not_inside_records(self):
        app=(UI/"AppUi.kt").read_text()
        for title,key in [("采购","purchase_invitation_notice"),("营业","business_invitation_notice")]:
            s=app.split('pageTitle = "'+title+'"',1)[1]
            self.assertIn(key,s[:650])
        self.assertIn("purchaseInviteUi.dialogs()",app)
        self.assertIn("sharedBusinessSection.invitationDialogs()",app)
    def test_pending_invitations_independent_of_date_and_owner_bound(self):
        src=(UI/"DailySharedPurchaseUi.kt").read_text()
        block=src.split("pendingInvitations = allInvitations.filter",1)[1].split("lastInviteCheck",1)[0]
        self.assertNotIn("covers(date)",block)
        self.assertIn('it.status == "PENDING"',block)
        self.assertIn("it.recipientBookId == bookId",block)
        self.assertIn("it.expiresAt",block)
        quick=(UI/"SharedInvitationUi.kt").read_text()
        self.assertIn("state.invitations.ownerAllowed",quick)
        self.assertIn("!state.stale",quick)
        self.assertIn("api.acceptDay(invitation, binding.bookId",quick)
        self.assertIn("api.importPreference(book.cloudBookId)",quick)
        self.assertIn("prior.enabled == importChoice",quick)
        self.assertNotIn("AppDatabase",quick)
    def test_business_native_readback_and_permission_direction(self):
        s=(UI/"SharedBusinessResetUi.kt").read_text()
        self.assertIn('g.recipient!=bookId || g.state!="INVITED"',s)
        self.assertIn("confirmed.revision==prompt.expectedRevision+1",s)
        self.assertIn('it.source==bookId && it.recipient==accepted.source && it.state=="ACTIVE"',s)
        self.assertIn("client.consent(reverse,allow)",s)
        self.assertIn("includeInventory=!coupledManagement",s)
    def test_server_authoritative_controls(self):
        c=(UI/"SharedManagementControls.kt").read_text()
        self.assertIn("settings = withContext(Dispatchers.IO) { client.read() }",c)
        self.assertIn("settings = null",c)
        self.assertNotIn("SharedPreferences",c)
        api=(JAVA/"sync/SharedManagementSettingsClient.kt").read_text()
        self.assertIn('raw.get("inventory_coupled") == true',api)
        self.assertIn('put("expected_revision", previous.revision)',api)
        t=(JAVA/"sync/CloudSyncManager.kt").read_text().split("internal fun sharedManagementRequest(",1)[1].split("private fun requireSession()",1)[0]
        self.assertIn("requestJsonOnce",t)
        self.assertIn("sharedInventoryReadCache.invalidate()",t)
if __name__=="__main__":unittest.main()

"""Static contract checks; not a substitute for device or HTTP integration tests."""
import pathlib
import unittest

ROOT=pathlib.Path(__file__).resolve().parents[1]
BASE=ROOT/"app/src/main/java/com/tianxian/fruit"
CLIENT=(BASE/"sync/UnifiedSharingClient.kt").read_text()
EDITOR=(BASE/"ui/SharedOriginalEditor.kt").read_text()
PANEL=(BASE/"ui/SharedBusinessMainPanel.kt").read_text()

class V100ClientContract(unittest.TestCase):
    def test_owner_edit_is_gated_and_recipient_edit_still_requires_edit(self):
        body=CLIENT.split("private fun editBody(",1)[1].split("private fun checkEditScope",1)[0]
        for token in ['g.source==book','g.state=="ACTIVE"','check(sharedOriginalLifecycleSupported())',
                      'require(g.access==SharingAccess.EDIT)', '.put("recipient",g.recipient)']:
            self.assertIn(token,body)
        self.assertIn('canonical(j.getString("recipient"))==g.recipient',CLIENT)
        self.assertIn('version==row.version || (g.source==book && row.version==0L)',CLIENT)
    def test_delete_requires_matching_authoritative_receipt(self):
        body=CLIENT.split("fun deleteSharedOriginal(",1)[1].split("internal data class OwnLifecycleSnapshot",1)[0]
        for token in ['check(sharedOriginalLifecycleSupported())','old.version>0',
                      'shared-delete-commit','shared_original_deleted_v100','getBoolean("deleted")',
                      'canonical(j.getString("operation_id"))==canonical(operation)',
                      'canonical(j.getString("source"))==g.source','canonical(j.getString("recipient"))==g.recipient',
                      'j.getString("original_record_id")==old.rowId','it==old.version+1L']:
            self.assertIn(token,body)
    def test_outgoing_ui_uses_exact_identity_hint_not_local_amount(self):
        self.assertIn('it.source==client.book && it.module==SharingModule.BUSINESS && it.state=="ACTIVE"',PANEL)
        self.assertIn('db.isV96SharedBusinessProtected(it.id)',PANEL)
        self.assertIn('SharedBusinessRow(id,record.storeName,"0.00",0L,false)',PANEL)
        self.assertIn('MainSharedAction(p,source)',PANEL)
        self.assertIn('(!sourceOwner && grant.access!=SharingAccess.EDIT)',EDITOR)
    def test_delete_has_explicit_confirmation_and_no_local_aggregate_write(self):
        self.assertIn('confirmDelete=true',EDITOR)
        self.assertIn('client.deleteSharedOriginal(grant,day,old',EDITOR)
        self.assertIn('runtime.cloud.scheduleAutoSync(it)',EDITOR)
        self.assertIn('不会自动重试',EDITOR)
        self.assertNotIn('deleteStoreDailyRecord(',EDITOR)
        self.assertNotIn('saveStoreDailyRecord(',EDITOR)
    def test_development_branch_cannot_publish(self):
        workflow=(ROOT/".github/workflows/build-apk.yml").read_text()
        self.assertIn("github.ref != 'refs/heads/dev/android-v1.5.1-shared-business-lifecycle'",workflow)

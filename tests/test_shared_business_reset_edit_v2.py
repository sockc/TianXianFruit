"""Shared business edit stays out of ordinary ledger/settlement."""
from pathlib import Path
import unittest
R=Path(__file__).resolve().parents[1]
B=R/"app/src/main/java/com/tianxian/fruit"
UI=(B/"ui/SharedBusinessResetUi.kt").read_text()
EDIT=(B/"ui/SharedBusinessEditDialog.kt").read_text()
class SharedEditTest(unittest.TestCase):
    def test_explicit_consent_and_exact_proof(self):
        for x in ('/edit-consent','expected_edit_revision','/edit-preview','/edit-commit','/edit-result'):
            self.assertIn(x,UI)
        self.assertIn('g.editAllowed',UI)
        self.assertIn('journal.save(request)',UI)
        self.assertIn('client.submit(request, true)',UI)
        self.assertIn('request.getLong("row_version") + 1',UI)
        self.assertNotIn('import com.tianxian.fruit.data',EDIT)
        self.assertIn('context.noBackupFilesDir',EDIT)
    def test_visible_failure(self):
        self.assertNotIn('if (!display.available) return@render',UI)
        self.assertIn('服务器共享营业未开启或账本未授权',UI)

    def test_shared_edit_uses_login_device_not_local_uuid(self):
        cloud=(B/"sync/CloudSyncManager.kt").read_text()
        identity=(B/"sync/SharedBusinessSessionIdentity.kt").read_text()
        helper=cloud.split("internal fun sharedBusinessResetDeviceId(expected: CloudSession): String {",1)[1].split("internal fun sharedBusinessResetRequest",1)[0]
        self.assertIn("serverDeviceId(actual)",helper)
        self.assertIn("sharedBusinessTokenDeviceId(actual) != device",helper)
        self.assertNotIn("ledgerManager.deviceId",helper)
        self.assertIn('optString("did")',identity)
        self.assertEqual(2,UI.count("cloud.sharedBusinessResetDeviceId(session)"))
        self.assertNotIn("cloud.sharedBusinessResetDeviceId()",UI)
        self.assertIn('if (body?.optString("device_id") != device)',cloud)
        self.assertIn('setOf("/edit-preview", "/edit-commit", "/edit-result")',cloud)

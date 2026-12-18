"""V1.4.35 rollback source contract, not a substitute for device acceptance."""
import hashlib
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
JAVA = ROOT / "app/src/main/java/com/tianxian/fruit"

class LegacySettlementRollbackTest(unittest.TestCase):
    def test_native_database_is_exact_pre_v115_baseline(self):
        # Git blob digest of V1.4.31.1 AppDatabase.kt. Any future change to
        # this stable core requires explicit review of this regression anchor.
        data = (JAVA / "data/AppDatabase.kt").read_bytes()
        digest = hashlib.sha1(b"blob " + str(len(data)).encode() + b"\0" + data).hexdigest()
        self.assertEqual("7b969b8cb19c37f7223478dde24c899f4ff3170c", digest)

    def test_legacy_cutoff_ui_and_native_write(self):
        ui = (JAVA / "ui/AppUi.kt").read_text()
        source = (JAVA / "data/AppDatabase.kt").read_text()
        dialog = ui.split("settleThroughPartnerId?.let { partnerId ->", 1)[1].split("private fun SettlementStatsContent", 1)[0]
        self.assertIn("db.settlePartnerThroughDate(", dialog)
        self.assertIn("if (result.success) onChanged()", dialog)
        cutoff = source.split("fun settlePartnerThroughDate(", 1)[1].split("private fun moneyForMessage", 1)[0]
        self.assertIn("getPartnerFundBalances(endDate)", cutoff)
        self.assertIn("截至 $endDate 已经结清，无需再次处理", cutoff)
        self.assertIn('put("settlement_kind", "CUTOFF_CENTER")', cutoff)
        self.assertIn('put("settled_amount", amount)', cutoff)
        self.assertEqual(cutoff.count('db.insert('), 1)
        self.assertIn("db.setTransactionSuccessful()", cutoff)
        self.assertIn("db.endTransaction()", cutoff)
        self.assertNotIn("DirectBusinessV115", ui)
        self.assertFalse(list(JAVA.rglob("Direct*V115*.kt")))

    def test_signed_candidate_uses_reviewed_ui(self):
        # Pin the exact pilot UI AND independently recover the reviewed stable UI
        # by removing only the two inventory mode insertion ranges. Any change
        # elsewhere (including settlement or the purchase import path) fails.
        data = (JAVA / "ui/AppUi.kt").read_bytes()
        # Undo only the intentionally deleted redundant purchase navigation
        # in-memory, then preserve every existing baseline hash assertion.
        removed = """        // Shortcut into the same ledger plan; protect unsaved purchase drafts.
        if (editingOrderId == null && canOpenCollaboration && !dailyShared.enabled) {
            item {
                TextButton(
                    onClick = {
                        focusManager.clearFocus()
                        onRequestLeave { onOpenCollaboration() }
                    },
                    modifier = Modifier.fillMaxWidth().height(38.dp)
                ) {
                    Text("👥 协同采购 · 查看待采购及成员进度")
                }
            }
        }

""".encode("utf-8")
        anchor = b"        if (\n            editingOrderId == null &&\n            hasAssistBillData\n        ) {"
        self.assertNotIn(removed, data)
        self.assertEqual(data.count(anchor), 1)
        data = data.replace(anchor, removed + anchor, 1)
        digest = hashlib.sha1(b"blob " + str(len(data)).encode() + b"\0" + data).hexdigest()
        self.assertEqual("50a36782a9dc3d53e4ba289376e3cc3f54b89cf4", digest)
        # RC6 only: recover the prior purchase batch-scope decision.
        rc6_lines=data.splitlines(keepends=True)
        rc6_lines[8551:8557]=b'        val sharing = dailyShared.invitations.incoming.any { it.status == "ACCEPTED" } ||\n            dailyShared.invitations.outgoing.any { it.status == "ACCEPTED" } || dailyShared.rows.isNotEmpty()\n'.splitlines(keepends=True)
        data=b"".join(rc6_lines)
        digest=hashlib.sha1(b"blob "+str(len(data)).encode()+b"\0"+data).hexdigest()
        self.assertEqual("721d00cac1cec85c0a10a0e8c1647aca8d47cbcd", digest)
        # Reverse only the RC3 reviewed management and import/UI changes.
        rc3_lines=data.splitlines(keepends=True)
        rc3_reverse_ranges=[
            (849, 850, b''),
            (1163, 1171, b''),
            (1515, 1521, b''),
            (1547, 1548, b'                            workDate = businessWorkDate,\n'),
            (1549, 1554, b''),
            (7960, 7961, b''),
            (7981, 7988, b''),
            (7993, 7994, b'        }, onOpenManagement = { shareManagementRequest++ })\n'),
            (8390, 8547, b''),
            (9159, 9160, b'                                modifier = Modifier.clickable { shareManagementRequest++ }\n'),
            (9388, 9389, b'                                    inventoryByProductUnit[id to row.unit]?.remainingQuantity\n'),
            (9390, 9391, b''),
            (9419, 9420, b'                                        inventoryByProductUnit[\n'),
            (9421, 9422, b'                                        ]?.remainingQuantity\n'),
            (9423, 9425, b''),
            (9440, 9441, b'                                importPreviousInventory()\n'),
            (11095, 11096, b''),
            (11121, 11122, b'        stock = if (!completed) inventoryQuantity?.let { "${fmt(it)}${item.unit}" } ?: "\xe2\x80\x94" else null,\n'),
            (11135, 11137, b''),
            (11437, 11438, b'                        Text(inventoryQuantity?.let { cleanNumber(it) } ?: "0", fontWeight = FontWeight.SemiBold, maxLines = 1)\n'),
            (11489, 11520, b''),
            (11529, 11531, b''),
            (12670, 12674, b'        },pageState=sharedBusinessPageState,purchaseManagement={\n            CollaborativePurchaseContent(db=db,dataVersion=dataVersion,currentBook=currentBook,\n                cloudSyncManager=cloudSyncManager,onChanged=onChanged)\n        })\n'),
        ]
        for start,end,old in reversed(rc3_reverse_ranges):
            rc3_lines[start:end]=old.splitlines(keepends=True)
        data=b"".join(rc3_lines)
        digest=hashlib.sha1(b"blob "+str(len(data)).encode()+b"\0"+data).hexdigest()
        self.assertEqual("3497c7896a07ed3b97b64198f167e288d186edfa", digest)
        # RC2 invitation entry ranges only. Recover exact RC1 before
        # independently recovering both earlier reviewed baselines.
        rc2_lines = data.splitlines(keepends=True)
        rc2_reverse_ranges = [
            (7960, 7967, b''),
            (8902, 8906, b''),
            (9787, 9788, b''),
            (12519, 12520, b''),
            (12534, 12538, b''),
        ]
        for start,end,old in reversed(rc2_reverse_ranges):
            rc2_lines[start:end] = old.splitlines(keepends=True)
        data = b"".join(rc2_lines)
        digest = hashlib.sha1(b"blob " + str(len(data)).encode() + b"\0" + data).hexdigest()
        self.assertEqual("58117b5bfbc8cd07460814d9eaa66419597b7a72", digest)
        # V1.4.37 stage 1: reverse only the reviewed purchase-UI ranges
        # before checking both previously reviewed stable hashes.
        candidate = data.splitlines(keepends=True)
        reverse_ranges = [
            (7959, 7960, b''),
            (8938, 8939, b'                        Spacer(Modifier.width(18.dp))\n'),
            (8954, 8969, b''),
            (9006, 9007, b'            item(key = "inline_shared_purchase") {\n'),
            (9776, 9786, b''),
        ]
        for start, end, old in reversed(reverse_ranges):
            candidate[start:end] = old.splitlines(keepends=True)
        data = b"".join(candidate)
        digest = hashlib.sha1(b"blob " + str(len(data)).encode() + b"\0" + data).hexdigest()
        self.assertEqual("73bec657c08ff3e021c30e43d28357ad11df9698", digest)
        lines = data.splitlines(keepends=True)
        self.assertIn(b"SharedInventoryLiveContent", b"".join(lines[7195:7221]))
        self.assertIn(b"InventoryModeSelector", b"".join(lines[7232:7245]))
        stable = b"".join(lines[:7195] + lines[7221:7232] + lines[7245:])
        stable_digest = hashlib.sha1(b"blob " + str(len(stable)).encode() + b"\0" + stable).hexdigest()
        self.assertEqual("a825bb0e00aef0f953bd84db5e86b3bdd4bfe22d", stable_digest)

    def test_pilot_transport_and_shared_management_do_not_change_native_paths(self):
        transport = (JAVA / "sync/CloudSyncManager.kt").read_text()
        pilot = transport.split("internal fun sharedInventoryRequest(", 1)[1].split("internal fun sharedBusinessResetRequest(", 1)[0]
        self.assertIn('setOf("/snapshot", "/grants")', pilot)
        self.assertNotIn("/import-reference", pilot)
        self.assertIn('if (method == "POST")', pilot)
        self.assertIn('requestJsonOnce(actual.baseUrl, method, path, body, actual.token)', pilot)
        for file in ("SharedInventoryLiveContent.kt", "SharedInventoryManagementContent.kt"):
            content = (JAVA / "ui" / file).read_text()
            self.assertNotIn("AppDatabase", content)
            self.assertNotIn("/import-reference", content)

if __name__ == "__main__":
    unittest.main()

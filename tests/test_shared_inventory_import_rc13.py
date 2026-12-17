"""RC13 source guards; JVM decoder and upstream Gradle CI are separate."""
import unittest
from pathlib import Path
JAVA=Path(__file__).resolve().parents[1]/"app/src/main/java/com/tianxian/fruit"
class ImportGuard(unittest.TestCase):
    def test_no_native_write_or_personal_fallback_on_shared_failure(self):
        s=(JAVA/"ui/AppUi.kt").read_text()
        section=s.split("fun importSharedInventory(",1)[1].split("fun startBatchComplete()",1)[0]
        self.assertIn("db.sharedInventoryImportFruits()",section)
        self.assertIn('quantity = "1"',section)
        self.assertIn("if (!stillCurrent()) return@launch",section)
        self.assertIn("ImportMode.PERSONAL -> livePersonalImport.value()",section)
        self.assertIn("legacyPersonalAllowed(date,BusinessDayClock.currentDay())",section)
        self.assertIn('e.statusCode == 404 && e.message == "Not Found"',section)
        self.assertIn("未改用本人库存",section)
        self.assertNotIn("db.insert",section)
        self.assertNotIn("db.save",section)
        self.assertIn("stockImportReadAt",s)
        self.assertIn("stockTextOverride=sharedStockText",s)
    def test_same_management_page_and_independent_grants_hidden(self):
        s=(JAVA/"ui/AppUi.kt").read_text()
        self.assertIn("onOpenManagement = { openSharingManagement() }",s)
        self.assertIn("Modifier.clickable { openSharingManagement() }",s)
        self.assertIn("initialManagementTab=if(openPurchaseManagement) 1 else null",s)
        self.assertIn("SharedPurchaseManagementPanel(db, dataVersion, currentBook, cloudSyncManager, onChanged,onBusy)",s)
        view=(JAVA/"ui/SharedInventoryLiveContent.kt").read_text()
        self.assertIn("if (legacyManagement) Row",view)
        manage=(JAVA/"ui/SharedBusinessResetUi.kt").read_text()
        self.assertIn("busy=busy || gate.active || purchaseManagementBusy",manage)
        card=(JAVA/"ui/SimpleSharedPurchaseUi.kt").read_text()
        self.assertIn("childMutations.isNotEmpty()",card)
        self.assertIn("dismissOnBackPress = !managementBusy",card)
        self.assertIn('e.statusCode == 404 && e.message == "Not Found"',view)
    def test_fresh_legacy_and_strict_wire_contract(self):
        api=(JAVA/"sync/SharedManagementSettingsClient.kt").read_text()
        self.assertIn('raw.get("book_id") == book && raw.get("day") == day',api)
        self.assertIn('SharedInventoryImport.decode(raw.getJSONObject("reference"), book, day)',api)
        self.assertIn("invites.listInvitations()",api)
        self.assertIn("api.sent(book,selected,caps.period)",api)
        self.assertIn("api.dayRaw(selected,book,caps.period)",api)
        self.assertIn("setOf(day,today).all",api)
        data=(JAVA/"data/SharedInventoryImportData.kt").read_text()
        self.assertIn("enabled=1 AND deleted=0",data)
        self.assertIn("ambiguous.add(sid)",data)
        self.assertNotIn("INSERT",data)
if __name__=="__main__":unittest.main()

from pathlib import Path
import unittest

SOURCE = Path(__file__).resolve().parents[1] / "app/src/main/java/com/tianxian/fruit/ui/AppUi.kt"

class PurchaseShortcutRemovalTest(unittest.TestCase):
    def test_remove_only_duplicate_collaboration_shortcut(self):
        src = SOURCE.read_text(encoding="utf-8")
        self.assertNotIn("👥 协同采购 · 查看待采购及成员进度", src)
        self.assertNotIn("if (editingOrderId == null && canOpenCollaboration && !dailyShared.enabled)", src)
        self.assertIn('Text(if (sharing) "共享中" else "未共享"', src)
        self.assertIn('modifier = Modifier.clickable { openSharingManagement() }', src)
        self.assertIn('item(key = "shared_warning")', src)
        self.assertIn("HistoricalPurchaseAssistCard(", src)
        self.assertIn("SimpleSharedPurchaseCard(sharedSession", src)

if __name__ == "__main__":
    unittest.main()

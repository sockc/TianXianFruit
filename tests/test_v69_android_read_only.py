"""V69 Android read-only entry-point guard: no alternate legacy write path."""
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
APP = ROOT / "app/src/main/java/com/tianxian/fruit"

class V69AndroidReadOnlyGuard(unittest.TestCase):
    def test_dedicated_shell_does_not_open_legacy_database(self):
        source = (APP / "MainActivity.kt").read_text()
        branch = source.index("if (V69ReadOnlyPolicy.isDedicated(currentBook.name))")
        legacy = source.index("db =\n            AppDatabase(")
        self.assertLess(branch, legacy)
        self.assertIn("V69ReadOnlyScreen(", source[branch:legacy])
        self.assertIn("return", source[branch:legacy])
        self.assertIn("V69ReadOnlyPolicy.isDedicated(currentBook.name)) return", source)

    def test_dedicated_scope_cannot_use_ordinary_push(self):
        source = (APP / "sync/CloudSyncManager.kt").read_text()
        push = source[source.index("private fun canPushChange("):source.index("private fun canWriteCloudBook(")]
        self.assertIn("if (V69ReadOnlyPolicy.isDedicated(book.name)) return false", push)
        sync = source[source.index("fun syncCurrentBook("):]
        self.assertLess(sync.index("check(!V69ReadOnlyPolicy.isDedicated(book.name))"), sync.index("resolveCloudBook("))
        self.assertLess(sync.index("check(!V69ReadOnlyPolicy.isDedicated(cloudBook.name))"), sync.index("autoResolveStoredConflicts("))

    def test_new_reader_only_uses_allowlisted_reads(self):
        source = (APP / "sync/CloudSyncManager.kt").read_text()
        reader = source[source.index("fun readV69DatedBook("):source.index("private fun v69DailyScope(")]
        self.assertIn('prefix + "source"', reader)
        self.assertIn('prefix + "daily/amount-preview"', reader)
        self.assertIn('"/api/v1/ledger-v33/funds/balance"', reader)
        self.assertIn("check(before == after)", reader)
        self.assertNotIn("/commit", reader)
        self.assertNotIn("/sync/push", reader)
        self.assertNotIn("syncCurrentBook(", reader)

if __name__ == "__main__":
    unittest.main()

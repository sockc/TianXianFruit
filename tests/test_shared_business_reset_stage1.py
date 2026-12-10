"""Stage 1 display-only sharing: no ordinary DB writes or settlement integration."""
from pathlib import Path
import unittest
R=Path(__file__).resolve().parents[1]
B=R/"app/src/main/java/com/tianxian/fruit"
UI=(B/"ui/SharedBusinessResetUi.kt").read_text()
PAGE=(B/"ui/AppUi.kt").read_text()
POL=(B/"sync/SharedBusinessResetPolicy.kt").read_text()
class SharedBusinessResetTest(unittest.TestCase):
    def test_separate_display_and_history_fence(self):
        self.assertNotIn("import com.tianxian.fruit.data",UI)
        self.assertIn("context.noBackupFilesDir",UI)
        self.assertRegex(UI,r"Policy\.shouldPull\(day,\s*serverDay\)")
        # The V106 fallback remains today-only; V107 must check authorized intervals.
        self.assertRegex(UI,r"else\s+if\s*\(Policy\.shouldPull\(day,\s*serverDay\)\)\s*active\.values\.toList\(\)\s*else\s*emptyList\(\)")
        self.assertIn("Policy.allowsHistory(day,serverDay,it.historyPeriods)",UI)
        self.assertIn('!o.getBoolean("settlement_eligible")',UI)
        self.assertIn("cache.prune(active.mapValues",UI)
        self.assertIn("historyCache.prune(active.mapValues",UI)
        self.assertIn("Policy.allowsHistory(s.day,serverDay",UI)
        self.assertIn("val sharedBusinessSection = rememberSharedBusinessResetSection",PAGE)
        self.assertIn("item { renderSharedBusiness() }",PAGE)
    def test_complete_snapshot_and_revision(self):
        self.assertIn('o.getBoolean("complete")',UI)
        self.assertIn("rows.map { it.id }.distinct().size",UI)
        self.assertIn("snapshotRevision == activeRevision",POL)
        self.assertNotIn('"/sync/push',UI)

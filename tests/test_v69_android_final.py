"""Static scope/persistence guard; not device or server runtime acceptance."""
import unittest
from pathlib import Path
APP=Path(__file__).resolve().parents[1]/"app/src/main/java/com/tianxian/fruit/sync"
class V69FinalGuard(unittest.TestCase):
    def test_existing_protocol_and_single_journal(self):
        source=(APP/"CloudSyncManager.kt").read_text()
        daily=source[source.index("fun submitV69Daily("):source.index("fun recoverV69Daily(")]
        self.assertIn('scope.key + ".workflow"',daily)
        submit=source[source.index("fun submitV69Work("):source.index("fun recoverV69Work(")]
        self.assertIn("scope.key,null",submit)
        self.assertLess(submit.index(".commit()"),submit.index("dispatchV69Work("))
        dispatch=source[source.index("private fun dispatchV69Work("):source.index("fun downloadCloudBook(")]
        self.assertLess(dispatch.index("receipt = lookup()"),dispatch.index('proof.kind + "/commit"'))
        self.assertIn('proof.kind + "/operations/lookup"',dispatch)
        self.assertIn('"android/verify"',dispatch)
        self.assertLess(dispatch.index("found == expected.events.keys"),dispatch.index(".remove(key)"))
        self.assertNotIn('"/api/v1/sync/push"',dispatch)
        self.assertNotIn("randomUUID",dispatch)

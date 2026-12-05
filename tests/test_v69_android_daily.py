"""Static transaction isolation and immutable journal checks; not device acceptance."""
import unittest
from pathlib import Path
APP=Path(__file__).resolve().parents[1]/"app/src/main/java/com/tianxian/fruit/sync"

class V69DailyGuard(unittest.TestCase):
    def test_persistence_before_commit_and_recovery(self):
        s=(APP/"CloudSyncManager.kt").read_text()
        submit=s[s.index("fun submitV69Daily("):s.index("fun recoverV69Daily(")]
        self.assertLess(submit.index("fresh == consent"),submit.index("V69DailyEvidence.create"))
        self.assertLess(submit.index(".commit()"),submit.index("dispatchV69Daily("))
        recovery=s[s.index("fun recoverV69Daily("):s.index("private fun dispatchV69Daily(")]
        self.assertIn("V69DailyEvidence.decode",recovery)
        self.assertNotIn("V69DailyEvidence.create",recovery)
        dispatch=s[s.index("private fun dispatchV69Daily("):s.index("fun downloadCloudBook(")]
        self.assertLess(dispatch.index("receipt = lookup()"),dispatch.index('call("commit")'))
        self.assertIn("proof.matches(fresh)",dispatch)
        self.assertIn("JSONObject(proof.request.body)",dispatch)
        self.assertLess(dispatch.index("proof.verifyReadback"),dispatch.index(".remove(scope.key)"))
        self.assertNotIn("/sync/push",dispatch)
        self.assertNotIn("syncCurrentBook(",dispatch)

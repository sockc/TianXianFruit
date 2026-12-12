"""Static contract checks; JVM and server acceptance are independent."""
from pathlib import Path
import unittest

B = Path(__file__).resolve().parents[1] / "app/src/main/java/com/tianxian/fruit"
UI = (B / "ui/SharedBusinessResetUi.kt").read_text()
C = (B / "sync/CloudSyncManager.kt").read_text()
R = (B / "sync/SharedBusinessReferenceV109.kt").read_text()

class HistoricalReferenceEvidenceTest(unittest.TestCase):
    def test_historical_proof_never_opens_mutation(self):
        body=C.split("private fun confirmCachedReferenceV129(",1)[1].split("private fun referenceScopeMatchesV109(",1)[0]
        self.assertIn('referenceOwnEditProtected(book.id,receipt.target)',body)
        self.assertEqual(body.count('SharedBusinessReferenceV109.matchesLocal('),2)
        self.assertNotIn('sharedBusinessResetRequest(',body)
        self.assertNotIn('scheduleReferenceReadbackV109(',body)
        self.assertIn('day<=com.tianxian.fruit.ui.BusinessDayClock.currentDay()',body)
        self.assertIn('private fun Display.referenceItems():List<Reference.Item> = emptyList()',UI)
        self.assertIn('showIncludeControl=false',UI)

    def test_daily_proof_is_bound_and_requires_native_match(self):
        self.assertIn('raw.getString("recipient")==book && raw.getString("day")==day',UI)
        self.assertIn('grouped[item.key]?.singleOrNull()',UI)
        self.assertIn('cache.evidence(day,items).filterValues { nativeAccess.cachedConfirmed(day,it) }',UI)
        self.assertIn('integer(raw,"source_version")==item.version && integer(raw,"grant_revision")==item.grant',R)
        self.assertIn('require(proof.native?.day==day)',R)
        self.assertIn('if(status.state!="SERVER_COMMITTED")return null',R)

    def test_v115_does_not_revalidate_legacy_evidence_on_refresh(self):
        body=UI.split('private fun refreshLocked(day: String): Display {',1)[1].split('fun setDefault(',1)[0]
        for retired in ('readReferences(', 'readHistoryReferences(', 'mappings(g,', 'cache.storeEvidence(', 'wakeForSourceChanges('):
            self.assertNotIn(retired,body)
        self.assertIn('val direct=if(current)refreshDirect(day) else directState.unavailable()',body)
        self.assertIn('display.direct.visibleTotals(selectedDay).takeIf { display.online && !display.stale }',UI)
        screen=(B / "sync/DirectBusinessV115Screen.kt").read_text()
        self.assertIn('fresh && day == selectedDay && mode == DirectBusinessV115.Mode.DIRECT',screen)
        self.assertIn('actual.size==subscriptions.size && actual==expected',screen)

if __name__ == "__main__":
    unittest.main()

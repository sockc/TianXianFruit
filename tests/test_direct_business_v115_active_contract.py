"""V115 active paths: old helper source may remain, but cannot post or enter finance."""
from pathlib import Path
import unittest
B=Path(__file__).resolve().parents[1]/"app/src/main/java/com/tianxian/fruit"
C=(B/"sync/CloudSyncManager.kt").read_text()
S=(B/"sync/DirectBusinessV115Screen.kt").read_text()
R=(B/"sync/DirectFinanceRoute.kt").read_text()
M=(B/"ui/DirectFinanceModeUi.kt").read_text()
U=(B/"ui/SharedBusinessResetUi.kt").read_text()

class V115ActiveContract(unittest.TestCase):
    def test_transport_stopped_even_for_dormant_controllers(self):
        block=C.split("internal fun directBusinessV115Call(",1)[1].split("// V115 controller for callers",1)[0]
        self.assertIn('throw CloudApiException(409, "共享营业仅供查看和授权修改，已停止直接核算")',block)
        self.assertNotIn('requestJson(',block)
        self.assertNotIn('getSharedPreferences(',block)
        self.assertIn('mode == DirectBusinessV115.Mode.LEGACY && !directSeen',R)
        self.assertIn('catch (_: Exception) { route = DirectFinanceRoute.BLOCK }',M)
    def test_preference_readback_not_optimistic(self):
        self.assertIn('post.post(scope,"/preferences/set",request)',S)
        self.assertIn('val result=read(state,scope,post)',S)
        self.assertIn('actual.size==subscriptions.size && actual==expected',S)
        self.assertIn('fresh && day == selectedDay && mode == DirectBusinessV115.Mode.DIRECT',S)
        self.assertIn('copy(preferences = null, totals = null, fresh = false',S)
    def test_cutover_and_participation_entrypoints_removed(self):
        for token in ('cutoverProof?.let','client.commitDirectCutover(', 'client.previewDirectCutover(', 'client.setDirectPreference(', 'refreshDirect(', 'directBusinessV115Call('):
            self.assertNotIn(token,U)
        self.assertIn('showIncludeControl=false',U)
        self.assertIn('"/edit-commit"',U)

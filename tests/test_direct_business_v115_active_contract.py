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
    def test_transport_checks_scope_and_persists_direct_latch(self):
        for token in ('scope.body().all { body[it.key] == it.value }','sharedBusinessResetDeviceId(actual) == scope.device','check(!flags.getBoolean(latchKey, false))','flags.edit().putBoolean(latchKey, true).commit()'):
            self.assertIn(token,C)
        self.assertIn('mode == DirectBusinessV115.Mode.LEGACY && !directSeen',R)
        self.assertIn('catch (_: Exception) { route = DirectFinanceRoute.BLOCK }',M)
    def test_preference_readback_not_optimistic(self):
        self.assertIn('post.post(scope,"/preferences/set",request)',S)
        self.assertIn('val result=read(state,scope,post)',S)
        self.assertIn('actual.size==subscriptions.size && actual==expected',S)
        self.assertIn('fresh && day == selectedDay && mode == DirectBusinessV115.Mode.DIRECT',S)
        self.assertIn('copy(preferences = null, totals = null, fresh = false',S)
    def test_cutover_checks_local_pending_before_write(self):
        block=U.split('cutoverProof?.let { proof ->',1)[1].split('if (manage) SharedManagementPage(',1)[0]
        self.assertIn('check(cutoverReady())',block)
        self.assertLess(block.index('check(cutoverReady())'),block.index('client.commitDirectCutover('))
        self.assertIn('display.direct.preferences==proof.preferences',block)

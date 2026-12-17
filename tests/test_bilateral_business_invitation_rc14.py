"""Guard RC14 two-owner consent and the legacy/atomic transport boundary."""
import unittest
from pathlib import Path
JAVA=Path(__file__).resolve().parents[1]/"app/src/main/java/com/tianxian/fruit"
class BilateralTest(unittest.TestCase):
    def test_prompt_before_accept_and_explicit_legacy_behavior(self):
        ui=(JAVA/"ui/SharedBusinessResetUi.kt").read_text()
        self.assertIn("fun requestInvitation(target:Target)",ui)
        self.assertIn("fun requestAcceptance(g:Grant)",ui)
        self.assertIn("BusinessInvitationPermissionDialog(prompt,busy",ui)
        self.assertIn("mutableStateOf(!prompt.sending && !prompt.legacy && !expiredReverse)",ui)
        self.assertIn("var allowEdit by remember { mutableStateOf(false) }",ui)
        self.assertIn('if(e.statusCode==404 && e.message=="Not Found") null else throw e',ui)
        self.assertIn("require(!shareBack && !allowEdit)",ui)
        self.assertIn("bilateral.accept(requireNotNull(prompt.options),shareBack,allowEdit)",ui)
        self.assertIn("confirmed.revision==prompt.expectedRevision+1",ui)
        self.assertIn("returned.editRevision==saved.reverse.editRevision",ui)
        self.assertNotIn("decideInvitation(g,true)",ui)
        self.assertIn('if(prompt.legacy) "发送单向邀请"',ui)
    def test_grouped_peer_card_own_permission_stays_directional(self):
        ui=(JAVA/"ui/SharedBusinessResetUi.kt").read_text()
        self.assertIn("SharedBusinessPeerCard(target.label,received,sent",ui)
        self.assertIn('incoming?.state=="ACTIVE" && outgoing?.state=="ACTIVE" -> "双向共享"',ui)
        self.assertIn("client.consent(sent,allow)",ui)
        self.assertIn('change(bookId,sent.recipient,sent.revision,"REVOKE")',ui)
        self.assertIn('change(g.source,g.recipient,g.revision,"LEAVE")',ui)
        self.assertIn("display.snapshots.filter { it.source==selectedAccount }",ui)
    def test_paused_relationship_preserved_but_never_admitted(self):
        ui=(JAVA/"ui/SharedBusinessResetUi.kt").read_text()
        self.assertIn('setOf("INVITED","ACTIVE","PAUSED","EXPIRED")',ui)
        self.assertIn('"PAUSED" -> "已暂停"',ui)
        self.assertIn('"ACTIVE","PAUSED" -> "停止共享"',ui)
        self.assertIn('val active = grants.filter { it.recipient == book && it.state == "ACTIVE" }',ui)
        self.assertIn('sent.state in setOf("ACTIVE","PAUSED","EXPIRED")',ui)
        self.assertIn('sent?.savedEditAllowed==true)',ui)
        self.assertIn('(!allow && g.state in setOf("PAUSED","EXPIRED")',ui)
        self.assertIn('Bilateral.effectiveGrantState(o.getString("state"),expiresAt)',ui)
        self.assertIn('if(isActive) Visibility.periods(o) else emptyList()',ui)
        self.assertIn("建立双向营业共享；两边的修改权限独立管理",ui)
        self.assertIn("本次仅接收",ui)
    def test_new_transport_one_shot_and_exact_revisions(self):
        t=(JAVA/"sync/CloudSyncManager.kt").read_text().split("internal fun sharedBusinessBilateralRequest",1)[1].split("internal fun sharedManagementRequest",1)[0]
        self.assertIn("requestJsonOnce(actual.baseUrl",t)
        self.assertIn("sharedBusinessSessionKey(expected)",t)
        self.assertIn('setOf("/bilateral-invite", "/bilateral-accept")',t)
        c=(JAVA/"sync/SharedBusinessBilateralClient.kt").read_text()
        self.assertIn('put("expected_reverse_revision",o.reverse.revision)',c)
        self.assertIn('saved.reverse==o.reverse',c)
        self.assertIn('saved.reverse.revision==o.reverse.revision+1',c)
        self.assertNotIn("db.",c)
if __name__=="__main__":unittest.main()

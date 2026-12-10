"""Shared business edit stays out of ordinary ledger/settlement."""
from pathlib import Path
import unittest
R=Path(__file__).resolve().parents[1]
B=R/"app/src/main/java/com/tianxian/fruit"
UI=(B/"ui/SharedBusinessResetUi.kt").read_text()
EDIT=(B/"ui/SharedBusinessEditDialog.kt").read_text()
class SharedEditTest(unittest.TestCase):
    def test_explicit_consent_and_exact_proof(self):
        for x in ('/edit-consent','expected_edit_revision','/edit-preview','/edit-commit','/edit-result'):
            self.assertIn(x,UI)
        self.assertIn('g.editAllowed',UI)
        self.assertIn('journal.save(request)',UI)
        self.assertIn('client.submit(request, true)',UI)
        self.assertIn('request.getLong("row_version") + 1',UI)
        self.assertNotIn('import com.tianxian.fruit.data',EDIT)
        self.assertIn('context.noBackupFilesDir',EDIT)
    def test_visible_failure(self):
        self.assertNotIn('if (!display.available) return@render',UI)
        self.assertIn('服务器共享营业未开启或账本未授权',UI)

    def test_shared_edit_uses_login_device_not_local_uuid(self):
        cloud=(B/"sync/CloudSyncManager.kt").read_text()
        identity=(B/"sync/SharedBusinessSessionIdentity.kt").read_text()
        helper=cloud.split("internal fun sharedBusinessResetDeviceId(expected: CloudSession): String {",1)[1].split("internal fun sharedBusinessResetRequest",1)[0]
        self.assertIn("serverDeviceId(actual)",helper)
        self.assertIn("sharedBusinessTokenDeviceId(actual) != device",helper)
        self.assertNotIn("ledgerManager.deviceId",helper)
        self.assertIn('optString("did")',identity)
        self.assertEqual(2,UI.count("cloud.sharedBusinessResetDeviceId(session)"))
        self.assertNotIn("cloud.sharedBusinessResetDeviceId()",UI)
        self.assertIn('if (body?.optString("device_id") != device)',cloud)
        self.assertIn('setOf("/edit-preview", "/edit-commit", "/edit-result", "/overnight-options", "/overnight-preview", "/overnight-commit")',cloud)

    def test_same_shape_shared_card_today_only(self):
        page=(B/"ui/AppUi.kt").read_text()
        self.assertIn("当天营业记录 · 本人",page)
        self.assertIn("private fun SharedBusinessRecordCard",UI)
        self.assertIn('Text("共享", color = SharedBlue',UI)
        self.assertIn('Text("来源：$source"',UI)
        self.assertIn('if (editing) "正在编辑" else if (stale) "待同步" else if (canEdit) "可修改" else "仅查看"',UI)
        self.assertIn('if(history) Visibility.mayPull(d,serverDay',UI)
        self.assertIn('else current && d==day',UI)
        self.assertIn("if (isCurrent || display.historyEnabled) display.snapshots.forEach",UI)
        self.assertIn("共享记录不参与本人营业、统计或结算",UI)
        self.assertEqual(1,page.count("item { renderSharedBusiness() }"))
        self.assertLess(page.index("item { renderSharedBusiness() }"),page.index("val showBusinessEntryForm ="))
        for field in ("wechat_income","alipay_income","cash_income","expense","actual_start_time","actual_end_time"):
            self.assertIn(field,UI)
        self.assertNotIn("collapsed by remember",UI)

    def test_inline_form_uses_local_controls_and_keeps_draft(self):
        page=(B/"ui/AppUi.kt").read_text()
        self.assertNotIn("SharedBusinessEditDialog(",UI)
        self.assertNotIn("SharedBusinessEditDialog(",EDIT)
        self.assertIn("SharedBusinessInlineEditor(",UI)
        self.assertIn("gate.draft = SharedBusinessEditDraft(loaded)",UI)
        self.assertIn("var draft by mutableStateOf<SharedBusinessEditDraft?>",EDIT)
        self.assertIn("if (sharedEditGate.active) return false",page)
        self.assertIn('onEditGuardChange(true, "共享营业编辑", null,',page)
        self.assertIn("if (sharedEditGate.busy) null",page)
        for control in ("CompactNumberField","CompactIntegerField","StoreTimePickerField","CompactSelectButton","CompactReadOnlyField"):
            self.assertIn("internal fun "+control+"(",page)
            self.assertIn(control+"(",EDIT)
        self.assertIn("requester.bringIntoView()",UI)
        self.assertIn("gate.complete()",UI)
        self.assertIn("draft.refreshProof(loaded)",UI)
        self.assertIn("data.optString(it) != next.optString(it)",EDIT)
        self.assertIn("pendingEdit != null",UI)

    def test_implicit_local_entry_and_day_rollover_are_protected(self):
        page=(B/"ui/AppUi.kt").read_text()
        self.assertIn("implicitLocalDraftHasInput = todayRecords.isEmpty()",page)
        self.assertIn("val businessDirtyNow = implicitLocalDraftHasInput ||",page)
        self.assertIn("remember(currentBook.id, date, sharedSessionKey)",page)
        self.assertIn("if (!isCurrent && !display.historyEnabled && !display.visibilityEnabled && !gate.active && display.issue.isBlank() && pendingEdit == null && display.visibilityIntents.isEmpty()) return@render",UI)
        self.assertIn("if (gate.active && !editorRendered)",UI)
        self.assertIn("已跨营业日，不能继续修改",UI)

    def test_shared_records_collapse_only_untouched_local_form(self):
        page=(B/"ui/AppUi.kt").read_text()
        form=page.split("val showBusinessEntryForm =",1)[1].split("if (sharedEditGate.active)",1)[0]
        self.assertIn("(todayRecords.isEmpty() && !sharedBusinessSection.hasRecords)",form)
        self.assertIn("implicitLocalDraftHasInput",form)
        self.assertIn("newBusinessFormExpanded",form)
        self.assertIn("editingRecordId != null",form)
        self.assertIn("display.snapshots.any { it.rows.isNotEmpty() }",UI)
        self.assertIn("SharedBusinessSection(hasRecords, render, display.ownVisibility",UI)

    def test_overnight_additive_protocol_and_existing_recovery(self):
        self.assertIn('data.optJSONArray("overnight")',EDIT)
        self.assertIn('SharedBusinessOvernightPolicy.adjusted(',EDIT)
        self.assertIn('body.put("overnight_changes"',EDIT)
        self.assertIn('if (changes.isNotEmpty())',EDIT)
        self.assertIn('previous_revision',EDIT)
        self.assertIn('following_revision',EDIT)
        self.assertIn('unlocked && morning.following.editable',EDIT)
        self.assertIn('Text("昨日凌晨"',EDIT)
        self.assertIn('Text("凌晨收款"',EDIT)
        self.assertIn('OvernightYesterdayNumber(',EDIT)
        self.assertIn('OvernightAmountNumber(',EDIT)
        self.assertIn('!nextDay.isAfter(today)',EDIT)
        self.assertIn("draft.refreshProof(loaded)",UI)
        self.assertIn('journal.save(request)',UI)

    def test_local_today_delete_and_cancel_reuse_existing_guard(self):
        page=(B/"ui/AppUi.kt").read_text()
        cards=page.split('Text("当天营业记录 · 本人"',1)[1].split("val showBusinessEntryForm =",1)[0]
        self.assertIn('"删除"',cards)
        self.assertIn('protectHistoricalAction(',cards)
        self.assertIn('deleteRecord = record',cards)
        self.assertIn('onRequestLeave',cards)
        self.assertIn('OutlinedButton(',page)
        self.assertIn('onClick = { onRequestLeave { discardBusinessEdits() } }',page)
        self.assertIn('db.deleteStoreDailyRecord(r.id)',page)
        self.assertNotIn('deleteStoreDailyRecord',EDIT)

    def test_previous_night_separate_from_history(self):
        self.assertIn('response.optBoolean("overnight_previous_day_enabled",false)',UI)
        self.assertIn('fun nightOptions(',UI)
        self.assertIn('"/overnight-options"',UI)
        self.assertIn('"/overnight-preview"',UI)
        self.assertIn('"/overnight-commit"',UI)
        self.assertIn('if (lookup) "/edit-result"',UI)
        self.assertIn('gate.open(option.grant.source,option.record,nightOnly=true)',UI)
        self.assertIn('ordinaryUnlocked = unlocked && !draft.overnightOnly',EDIT)
        self.assertIn('body.put("overnight_only",true)',EDIT)
        self.assertIn('enabled=unlocked && morning.deductionEditable',EDIT)
        self.assertIn('morning.flags[i]=!morning.flags[i]',EDIT)
        self.assertIn('if (isCurrent || display.historyEnabled) display.snapshots.forEach',UI)
        self.assertIn('val history = clock0500 && response.optBoolean("history_enabled",false) && response.optBoolean("visibility_enabled",false)',UI)
        self.assertIn('if(history) Visibility.mayPull(d,serverDay',UI)
        self.assertIn('else current && d==day',UI)

    def test_operating_day_protocol_and_legacy_fallback(self):
        self.assertIn('get("/grants?book=$book&day_clock=0500")',UI)
        self.assertIn('clock0500 = response.optString("day_clock") == "0500"',UI)
        self.assertIn('day==BusinessDayClock.currentDay() && (clock0500 || day==Policy.today())',UI)
        self.assertIn('require(result.optString("day_clock")==request.optString("day_clock"))',UI)
        self.assertIn('if (data.has("day_clock")) body.put("day_clock",data.getString("day_clock"))',EDIT)
        self.assertIn('if (isCurrent && !display.historyEnabled && selectedDay==Policy.today() && display.nightEnabled',UI)
        self.assertIn('LocalDate.now(java.time.ZoneId.of("Asia/Shanghai"))',EDIT)

    def test_owner_visibility_and_history_never_enter_ledger(self):
        page=(B/"ui/AppUi.kt").read_text()
        self.assertIn('db.businessVisibilitySyncId(it.id,it.date)',page)
        self.assertIn('BusinessRecordVisibilityToggle(pending?.enabled ?: visibility.enabled',page)
        self.assertIn('"/visibility-default"',UI)
        self.assertIn('"/visibility-record"',UI)
        self.assertIn('row.recordId',UI)
        self.assertIn('state.defaultRevision',UI)
        self.assertIn('row.revision',UI)
        self.assertIn('if(history) cache.store(s)',UI)
        self.assertIn('if (!history) { cache.clear();lastOwn=null }',UI)
        self.assertIn('cache.pruneDates',UI)
        self.assertIn('cache.removeDay(g.source,day)',UI)
        self.assertIn('shared-business-v107-visibility',UI)
        self.assertIn('if(gate.overnightOnly) historicalNight!=null else canEdit',UI)
        self.assertIn('openNight(historicalNight)',UI)

    def test_visibility_queue_and_bounded_prefetch(self):
        journal=(B/"ui/SharedBusinessVisibilityJournal.kt").read_text()
        self.assertIn("AtomicFile",journal)
        self.assertIn("context.noBackupFilesDir",journal)
        self.assertIn("rows.none { it.key==intent.key }",journal)
        self.assertIn("visibilityJournal.add(intent)",UI)
        self.assertIn("QueuePolicy.decide(intent,state)",UI)
        self.assertIn("val confirmed=readOwn(intent.day)",UI)
        self.assertIn("if(history) flushVisibility()",UI)
        self.assertIn("client.prefetchOne(display,selectedDay)",UI)
        self.assertIn("(0L..6L)",UI)
        self.assertIn("Visibility.mayPull(day,display.serverDay",UI)
        self.assertIn("cache.needsRefresh(g.source,d,g.revision)",UI)

    def test_delta_and_confirmed_owner_cache(self):
        self.assertIn('response.optBoolean("history_delta_enabled",false)',UI)
        self.assertIn('SharedBusinessHistoryDelta.known(base)',UI)
        self.assertIn('SharedBusinessHistoryDelta.apply(usableBase,delta)',UI)
        self.assertIn('snapshot(full,book,g.source,day,g.revision)',UI)
        self.assertIn('if(!deltaEnabled) return snapshot(get("/history-snapshot?',UI)
        self.assertIn('Visibility.ownState(raw,book,day)',UI)
        self.assertIn('cache.storeOwn(day,raw)',UI)
        self.assertIn('val own=cache.cachedOwn(day)',UI)
        self.assertIn('require(age in 0L..900L)',UI)
        self.assertIn('cache.removeOwn(day)',UI)

    def test_ordinary_edit_never_sends_empty_overnight_change(self):
        self.assertNotIn("flags != originalFlags",EDIT)
        self.assertIn("sharedChannels.indices.any { i -> flags[i] != originalFlags[i] }",EDIT)
        self.assertIn('check(changed()) { "未指定凌晨修改内容" }',EDIT)
        self.assertIn("overnight[c.id]?.takeIf { it.changed() }?.change(c)",EDIT)
        self.assertIn('if (changes.isNotEmpty()) body.put("overnight_changes"',EDIT)
        self.assertIn("if (!morning.following.editable && !nextDay.isAfter(today))",EDIT)

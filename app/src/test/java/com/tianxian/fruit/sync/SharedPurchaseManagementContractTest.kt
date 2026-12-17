package com.tianxian.fruit.sync

import org.json.JSONObject
import org.junit.Test

class SharedPurchaseManagementContractTest {
    private val book="00000000-0000-0000-0000-000000000001"
    private val other="00000000-0000-0000-0000-000000000002"
    private fun preference()=JSONObject().put("book_id",book).put("enabled",true)
        .put("revision",3).put("automatic_import_available",true)
        .put("management_contract",2).put("purchase_enabled",false).put("effective_enabled",false)
    @Test fun pausedPreferenceKeepsSavedChoice() {
        val p=SharedPurchaseManagementContract.preference(preference(),book)
        check(p.enabled && p.purchaseEnabled==false && p.effectiveEnabled==false && p.revision==3L)
    }
    @Test fun strictIdentityAndAuthority() {
        val bad=listOf(preference().put("book_id",other),preference().put("revision","3"),
            preference().put("purchase_enabled","false"),preference().put("effective_enabled",true),
            preference().put("management_contract",3))
        bad.forEach { check(runCatching { SharedPurchaseManagementContract.preference(it,book) }.isFailure) }
    }
    @Test fun legacyDoesNotAdvertiseManagement() {
        val raw=JSONObject().put("book_id",book).put("enabled",false).put("revision",0)
        val p=SharedPurchaseManagementContract.preference(raw,book)
        check(p.purchaseEnabled==null && p.effectiveEnabled==null && !p.enabled)
        raw.put("effective_enabled",true)
        check(runCatching { SharedPurchaseManagementContract.preference(raw,book) }.isFailure)
    }
    private fun controls()=JSONObject().put("contract",2).put("grant_revision",8)
        .put("own_assigned_buyer",JSONObject().put("sync_id","own-partner").put("id",12).put("name","本人采购人"))
        .put("source_assigned_buyer",JSONObject().put("sync_id","peer-partner").put("id",19).put("name","来源采购人"))
        .put("import_preference",preference())
    @Test fun independentAssignmentsAndNullOwnBinding() {
        val c=SharedPurchaseManagementContract.controls(controls(),book)
        check(c.own?.id==12L && c.source?.id==19L && c.grantRevision==8L)
        val absent=SharedPurchaseManagementContract.controls(controls().put("own_assigned_buyer",JSONObject.NULL),book)
        check(absent.own==null && absent.source?.id==19L)
    }
    @Test fun incompleteAssignmentAndUnrelatedPreferenceRejected() {
        val missing=controls().also { it.remove("own_assigned_buyer") }
        val bad=listOf(missing,controls().put("grant_revision",0),controls().put("contract",1),
            controls().put("import_preference",preference().put("book_id",other)),
            controls().put("own_assigned_buyer",JSONObject().put("sync_id","p").put("id",1.5).put("name","错误")))
        bad.forEach { check(runCatching { SharedPurchaseManagementContract.controls(it,book) }.isFailure) }
    }
}

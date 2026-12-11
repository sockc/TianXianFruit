package com.tianxian.fruit.ui

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tianxian.fruit.data.*
import com.tianxian.fruit.sync.NaturalCashFlagPresence
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

/**
 * Book-isolated edit metadata, NOT part of official business/settlement data.
 * Stable sync IDs are resolved by CustomerCloudBridge before network upload.
 */
internal object OvernightReceiptRefresh {
    val revision = mutableIntStateOf(0)
    fun changed() { revision.intValue += 1 }
}

internal enum class OvernightChannelSave { SAVED, UNCHANGED, CONFLICT, FAILED }

internal class OvernightReceiptDraftStore(context: Context, bookId: String) {
    private val prefs=context.getSharedPreferences(
        "overnight_receipts_${bookId.hashCode()}",Context.MODE_PRIVATE)

    fun snapshots(): List<OvernightReceiptSnapshot> = runCatching {
        val a=JSONArray(prefs.getString("snapshots","[]"))
        buildList {
            for(i in 0 until a.length()) {
                val j=a.optJSONObject(i) ?: continue
                val s=OvernightReceiptSnapshot(
                    calendarDate=j.optString("date"),
                    storeId=j.optLong("store"),
                    partnerId=j.optLong("partner"),
                    wechat=j.optDouble("wechat",Double.NaN),
                    alipay=j.optDouble("alipay",Double.NaN),
                    cash=j.optDouble("cash",0.0),
                    // Old V121 snapshots were set for both payment channels.
                    wechatRecorded=j.optBoolean("wechat_recorded",true),
                    alipayRecorded=j.optBoolean("alipay_recorded",true),
                    cashRecorded=j.optBoolean("cash_recorded",false)
                )
                if(s.storeId>=0 && s.partnerId>0 &&
                    listOf(s.wechat,s.alipay,s.cash).all { it.isFinite() && it>=0.0 }) add(s)
            }
        }
    }.getOrElse { emptyList() }

    fun naturalDrafts(): List<NaturalDayReceiptDraft> = runCatching {
        val a=JSONArray(prefs.getString("natural","[]"))
        buildList {
            for(i in 0 until a.length()) {
                val j=a.optJSONObject(i) ?: continue
                val s=NaturalDayReceiptDraft(j.optString("date"),j.optLong("store"),
                    j.optLong("partner"),j.optDouble("wechat",Double.NaN),
                    j.optDouble("alipay",Double.NaN),j.optDouble("cash",0.0),
                    j.optBoolean("deduct_wechat",true),j.optBoolean("deduct_alipay",true),
                    j.optDouble("saved_wechat",Double.NaN).takeIf { it.isFinite() },
                    j.optDouble("saved_alipay",Double.NaN).takeIf { it.isFinite() },
                    j.optDouble("saved_cash",Double.NaN).takeIf { it.isFinite() },
                    // Pre-V123 cash was never deducted; preserve that
                    // behavior on previously saved draft records.
                    j.optBoolean("deduct_cash",false))
                if(s.storeId>0 && s.partnerId>0 &&
                    listOf(s.wechat,s.alipay,s.cash).all { it.isFinite() && it>=0.0 }) add(s)
            }
        }
    }.getOrElse { emptyList() }

    /**
     * Read the original JSON field presence, not the defaulted data-class
     * value. Old persisted natural-day receipts omit deduct_cash entirely.
     * Missing/duplicate/unreadable rows are not evidence of an explicit edit.
     */
    fun cashFlagPresence(date: String, partnerId: Long): NaturalCashFlagPresence =
        runCatching {
            val rows = JSONArray(prefs.getString("natural", "[]"))
            val matches = mutableListOf<JSONObject>()
            for (i in 0 until rows.length()) {
                val row = rows.optJSONObject(i) ?: continue
                if (row.optString("date") == date && row.optLong("partner") == partnerId) {
                    matches.add(row)
                }
            }
            when {
                matches.size != 1 -> NaturalCashFlagPresence.UNKNOWN
                matches[0].has("deduct_cash") -> NaturalCashFlagPresence.EXPLICIT
                else -> NaturalCashFlagPresence.LEGACY_ABSENT
            }
        }.getOrDefault(NaturalCashFlagPresence.UNKNOWN)

    // Review markers are auxiliary UI metadata. They never alter a saved
    // business value, and are refreshed independently from ledger settlement.
    private fun reviewKey(date: String, partner: Long) = "$date|$partner"
    private fun reviewSet(): MutableSet<String> =
        prefs.getStringSet("needs_review", emptySet())?.toMutableSet()
            ?: mutableSetOf()

    fun pendingCollectors(date: String): Set<Long> =
        reviewSet().mapNotNull { key ->
            val sep = key.lastIndexOf('|')
            if (sep > 0 && key.substring(0, sep) == date)
                key.substring(sep + 1).toLongOrNull() else null
        }.toSet()

    fun acknowledgeReview(date: String, partner: Long): Boolean = synchronized(prefs) {
        val all = reviewSet()
        if (!all.remove(reviewKey(date, partner))) return true
        val ok = prefs.edit().putStringSet("needs_review", all).commit()
        if (ok) OvernightReceiptRefresh.changed()
        return ok
    }

    /** Compare and merge inside the same preference lock as remote snapshot writes. */
    fun saveChannel(calendarDate:String,storeId:Long,partnerId:Long,channel:String,
        expected:Double?,requested:Double?):OvernightChannelSave = synchronized(prefs) {
        val saved=snapshots()
        val merged=OvernightReceiptPolicy.mergeChannelEdit(calendarDate,storeId,partnerId,
            channel,expected,requested,saved) ?: return OvernightChannelSave.CONFLICT
        val existing=saved.singleOrNull { it.calendarDate==calendarDate && it.partnerId==partnerId }
        if(existing==merged || (existing==null && requested==null))
            return OvernightChannelSave.UNCHANGED
        if(saveSnapshot(merged)) OvernightChannelSave.SAVED else OvernightChannelSave.FAILED
    }

    fun saveSnapshot(s: OvernightReceiptSnapshot): Boolean = synchronized(prefs) {
        val savedRows=snapshots()
        val matches=savedRows.filter {
            it.calendarDate == s.calendarDate && it.partnerId == s.partnerId
        }
        val old=matches.singleOrNull()
        if(old==s) return true
        val next=OvernightReceiptPolicy.replace(s,savedRows) ?: return false
        val a=JSONArray()
        next.forEach { row ->
            a.put(JSONObject().put("date",row.calendarDate)
                .put("store",row.storeId).put("partner",row.partnerId)
                .put("wechat",row.wechat).put("alipay",row.alipay).put("cash",row.cash)
                .put("wechat_recorded",row.wechatRecorded)
                .put("alipay_recorded",row.alipayRecorded)
                .put("cash_recorded",row.cashRecorded))
        }
        val changed = old == null ||
            old.wechat != s.wechat || old.alipay != s.alipay || old.cash != s.cash ||
            old.wechatRecorded != s.wechatRecorded ||
            old.alipayRecorded != s.alipayRecorded ||
            old.cashRecorded != s.cashRecorded
        val flags = reviewSet()
        if (changed) {
            OvernightReceiptPolicy.affectedBusinessDays(s.calendarDate).forEach { day ->
                flags.add(reviewKey(day,s.partnerId))
            }
        }
        val saved = prefs.edit().putString("snapshots", a.toString())
            .putStringSet("needs_review", flags).commit()
        if (saved) OvernightReceiptRefresh.changed()
        return saved
    }

    fun saveNatural(s: NaturalDayReceiptDraft): Boolean {
        return synchronized(prefs) {
        if (runCatching { LocalDate.parse(s.businessDate) }.getOrNull()==null ||
            s.storeId<=0 || s.partnerId<=0 ||
            listOf(s.wechat,s.alipay,s.cash).any { !it.isFinite() || it<0.0 }) return false
        val before=naturalDrafts()
        // Preserve field absence for unrelated pre-V123 drafts. Rewriting a
        // whole SharedPreferences array must not silently turn an old implicit
        // cash=false into an explicit user choice. A true edit is persisted.
        val legacyMissingCashKeys = mutableSetOf<Pair<String, Long>>()
        val originalRows = runCatching {
            JSONArray(prefs.getString("natural", "[]"))
        }.getOrDefault(JSONArray())
        for (i in 0 until originalRows.length()) {
            val old = originalRows.optJSONObject(i) ?: continue
            if (!old.has("deduct_cash")) {
                legacyMissingCashKeys.add(old.optString("date") to old.optLong("partner"))
            }
        }
        // An unchanged snapshot is not a new manual edit. Avoid waking the UI
        // and creating a new local write on repeated pulls/recompositions.
        val matching = before.filter {
            it.businessDate == s.businessDate && it.partnerId == s.partnerId
        }
        if (matching.size == 1 && matching.first() == s) return true
        // The position shown here is where the collector's one adjusted
        // natural-day source was first saved, not the collector's identity.
        val next=before.filterNot {
            it.businessDate==s.businessDate && it.partnerId==s.partnerId
        }+s
        val a=JSONArray()
        next.forEach { row ->
            a.put(JSONObject().put("date",row.businessDate)
                .put("store",row.storeId).put("partner",row.partnerId)
                .put("wechat",row.wechat).put("alipay",row.alipay).put("cash",row.cash)
                .put("deduct_wechat",row.deductWechat)
                .put("deduct_alipay",row.deductAlipay)
                .apply {
                    if (row.deductCash ||
                        (row.businessDate to row.partnerId) !in legacyMissingCashKeys) {
                        put("deduct_cash", row.deductCash)
                    }
                }
                .put("saved_wechat",row.savedWechat)
                .put("saved_alipay",row.savedAlipay)
                .put("saved_cash",row.savedCash))
        }
        val saved = prefs.edit().putString("natural",a.toString()).commit()
        if (saved) OvernightReceiptRefresh.changed()
        return saved
        }
    }

    /**
     * Only delete the *position-owned* original natural-day helper source.
     * A calendar-morning receipt belongs to the collector, even when their
     * original stall is deleted. Never modify snapshots on a sale deletion.
     */
    fun clearForDeletedBusiness(
        businessDate: String,
        storeId: Long
    ): Boolean = synchronized(prefs) {
        if (storeId <= 0L || runCatching {
                LocalDate.parse(businessDate)
            }.isFailure) return false
        val before = naturalDrafts()
        val after = before.map {
            OvernightReceiptDeletionPolicy.clearedNatural(it, businessDate, storeId)
        }
        if (after == before) return true
        val original = runCatching { JSONArray(prefs.getString("natural", "[]")) }
            .getOrElse { return false }
        val json = JSONArray()
        for (index in 0 until original.length()) {
            val raw = original.optJSONObject(index)
            if (raw == null || raw.optString("date") != businessDate || raw.optLong("store") != storeId) {
                json.put(original.opt(index))
                continue
            }
            val cleared = after.firstOrNull {
                it.businessDate == businessDate && it.storeId == storeId &&
                    it.partnerId == raw.optLong("partner")
            }
            if (cleared != null) {
                raw.put("wechat", cleared.wechat).put("alipay", cleared.alipay)
                    .put("cash", cleared.cash).put("deduct_wechat", cleared.deductWechat)
                    .put("deduct_alipay", cleared.deductAlipay).put("deduct_cash", cleared.deductCash)
                raw.remove("saved_wechat")
                raw.remove("saved_alipay")
                raw.remove("saved_cash")
            }
            json.put(raw)
        }
        val flags = reviewSet()
        before.filter { row ->
            row.businessDate == businessDate && row.storeId == storeId &&
                !OvernightReceiptDeletionPolicy.isClearedNatural(row)
        }.forEach { row ->
            flags.add(reviewKey(businessDate, row.partnerId))
        }
        val ok = prefs.edit().putString("natural", json.toString())
            .putStringSet("needs_review", flags).commit()
        if (ok) OvernightReceiptRefresh.changed()
        return ok
    }

    fun findSnapshot(date:String,partner:Long): OvernightReceiptSnapshot? =
        snapshots().firstOrNull { it.calendarDate==date && it.partnerId==partner }

    fun findNatural(date:String,store:Long,partner:Long): NaturalDayReceiptDraft? =
        naturalDrafts().firstOrNull {
            it.businessDate==date && it.storeId==store && it.partnerId==partner
        }
}

internal data class OvernightInlineState(
    val previous: OvernightReceiptSnapshot?,
    val following: OvernightReceiptSnapshot?,
    val deductWechat: Boolean,
    val deductAlipay: Boolean,
    val deductCash: Boolean,
    val hasConflict: Boolean
)

private fun displayOvernight(value: Double?): String =
    value?.takeIf { it>0.0 }?.let {
        String.format(Locale.CHINA,"%s",if(it%1.0==0.0) it.toLong().toString()
        else String.format(Locale.CHINA,"%.2f",it).trimEnd('0').trimEnd('.'))
    } ?: "－"

/**
 * Small number only, directly under the original channel input.
 * No dedicated always-visible input or separate "today total" mode.
 */
@Composable
internal fun OvernightInlineNumber(
    bookId: String,
    date: String,
    storeId: Long?,
    partnerId: Long?,
    channel: String,
    tick: Int,
    onChanged: () -> Unit
) {
    val context=androidx.compose.ui.platform.LocalContext.current
    val store=remember(context,bookId) { OvernightReceiptDraftStore(context,bookId) }
    val morning=remember(date) {
        runCatching { LocalDate.parse(date).plusDays(1) }.getOrNull()
    }
    val refreshVersion = OvernightReceiptRefresh.revision.intValue
    val snapshot=remember(bookId,tick,date,partnerId,refreshVersion) {
        if (morning!=null && partnerId!=null)
            store.snapshots().filter { it.calendarDate==morning.toString() && it.partnerId==partnerId }.singleOrNull()
        else null
    }
    val amount=snapshot?.amount(channel)
    var open by remember(bookId,date,storeId,partnerId,channel) { mutableStateOf(false) }
    var input by remember(bookId,date,storeId,partnerId,channel) { mutableStateOf("") }
    var error by remember(bookId,date,storeId,partnerId,channel) { mutableStateOf("") }
    var baseline by remember(bookId,date,storeId,partnerId,channel) { mutableStateOf<Double?>(null) }
    OvernightAmountNumber(amount,enabled=partnerId!=null) {
        error=""
        baseline=amount
        input=amount?.let { if(it==0.0) "0" else
            String.format(Locale.US,"%.2f",it) }.orEmpty()
        open=true
    }
    if(open && morning!=null && partnerId!=null) {
        AlertDialog(
            onDismissRequest={open=false},
            title={Text("修改凌晨${when(channel) {"WECHAT"->"微信";"ALIPAY"->"支付宝";else->"现金"}}收款")},
            text={
                Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    Text("${morning} 凌晨收款，归属 ${date} 营业；0表示已确认没有收款，留空表示未登记。",
                        style=MaterialTheme.typography.bodySmall)
                    OutlinedTextField(value=input,onValueChange={input=it},
                        singleLine=true,
                        label={Text("凌晨金额（元）")},
                        keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal))
                    if(morning.isAfter(LocalDate.now(ZoneId.of("Asia/Shanghai"))))
                        Text("需在次日凌晨发生后才能记录。",color=MaterialTheme.colorScheme.error)
                    if(error.isNotBlank())
                        Text(error,color=MaterialTheme.colorScheme.error)
                }
            },
            confirmButton={
                TextButton(onClick={
                    val money=input.takeIf { it.isNotBlank() }?.toDoubleOrNull()
                    if(input.isNotBlank() && (money==null || !money.isFinite() ||
                            money<0.0 || money>100000000.0)) {
                        error="金额格式不正确";return@TextButton
                    }
                    if(morning.isAfter(LocalDate.now(ZoneId.of("Asia/Shanghai")))) {
                        error="不能提前登记未来的凌晨收款";return@TextButton
                    }
                    when(store.saveChannel(morning.toString(),storeId ?: 0L,partnerId,channel,baseline,money)) {
                        OvernightChannelSave.SAVED -> { open=false;onChanged() }
                        OvernightChannelSave.UNCHANGED -> { open=false }
                        OvernightChannelSave.CONFLICT -> {
                            error="该凌晨收款已变化或存在重复记录，请取消后重新打开核对；其他渠道未被覆盖"
                        }
                        OvernightChannelSave.FAILED -> error="保存失败，请重新同步后再试"
                    }
                },enabled=!morning.isAfter(LocalDate.now(ZoneId.of("Asia/Shanghai")))) {Text("保存")}
            },
            dismissButton={TextButton(onClick={open=false}){Text("取消")}}
        )
    }
}

/**
 * The previous (calendar) day's selling session may extend past 23:59.
 * For the selected natural date D the "昨日凌晨" row is ONLY the snapshot
 * stamped D 00:00 onwards, never D-1 00:00 or a prior selling session.
 */
@Composable
internal fun OvernightYesterdayNumber(
    amount: Double?,
    deducted: Boolean,
    enabled: Boolean = true,
    onToggle: () -> Unit
) {
    val show=amount!=null && amount>0.005
    Text(
        text=if(show) displayOvernight(amount) else "－",
        modifier=Modifier.fillMaxWidth()
            .clickable(enabled=show && enabled,onClick=onToggle)
            .padding(vertical=2.dp),
        color=when {
            !show -> Color.Gray
            deducted -> Color(0xFF098A50)
            else -> Color(0xFFD43D42)
        },
        textAlign=androidx.compose.ui.text.style.TextAlign.Center,
        fontSize=10.sp,
        fontWeight=if(show) FontWeight.SemiBold else FontWeight.Normal,
        maxLines=1
    )
}

/** Pure presentation: local and shared editors use the exact same small number. */
@Composable
internal fun OvernightAmountNumber(amount:Double?,enabled:Boolean,onClick:()->Unit) {
    Text(displayOvernight(amount),
        modifier=Modifier.fillMaxWidth().clickable(enabled=enabled,onClick=onClick)
            .padding(top=2.dp,bottom=2.dp),
        fontSize=10.sp,color=if(amount==null) Color.Gray else Color(0xFF0A9566),
        textAlign=androidx.compose.ui.text.style.TextAlign.Center,maxLines=1)
}

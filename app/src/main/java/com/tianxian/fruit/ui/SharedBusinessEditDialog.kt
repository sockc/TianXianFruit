package com.tianxian.fruit.ui

import android.content.Context
import android.util.AtomicFile
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import java.math.BigDecimal

/** Exact request journal, separate from all book and snapshot data. Never stores credentials. */
internal class SharedBusinessEditJournal(context: Context, identity: String) {
    private val key = MessageDigest.getInstance("SHA-256").digest(identity.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it.toInt() and 255) }
    private val dir = File(context.noBackupFilesDir, "shared-business-edit-v2")
    private val file = AtomicFile(File(dir, "$key.json"))
    fun read(): JSONObject? = try { JSONObject(file.readFully().toString(Charsets.UTF_8)) }
        catch (e: java.io.FileNotFoundException) {
            if (file.baseFile.exists() || File(file.baseFile.path + ".bak").exists()) throw e
            null
        }
    @Synchronized fun save(request: JSONObject) {
        val prior = read()
        require(prior == null || prior.toString() == request.toString()) { "存在未确认的原修改" }
        check(dir.exists() || dir.mkdirs())
        val stream = file.startWrite()
        try { stream.write(request.toString().toByteArray(Charsets.UTF_8)); file.finishWrite(stream) }
        catch (e: Exception) { file.failWrite(stream); throw e }
    }
    @Synchronized fun clear() { file.delete() }
}

@Composable internal fun SharedBusinessUnavailable(reason: String) {
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(10.dp)) {
            Text("共享营业", fontWeight = FontWeight.SemiBold)
            Text(reason, style = MaterialTheme.typography.labelSmall)
        }
    }
}

internal data class SharedEditCollector(val id: String, val name: String, val wechat: String,
    val alipay: String, val cash: String)
private fun JSONArray.asObjects() = (0 until length()).map { getJSONObject(it) }
private fun normalizedMoney(text: String) = text.ifBlank { "0" }
private fun validMoney(text: String): Boolean = runCatching {
    val value = normalizedMoney(text)
    require(value.matches(Regex("[0-9]{1,7}(?:\\.[0-9]{1,2})?")))
    BigDecimal(value) <= BigDecimal("1000000.00")
}.getOrDefault(false)

/** Editor state belongs to the business page, not a lazy list item. */
internal class SharedBusinessInlineGate {
    var target by mutableStateOf<Pair<String,String>?>(null)
    var draft by mutableStateOf<SharedBusinessEditDraft?>(null)
    var busy by mutableStateOf(false)
    var error by mutableStateOf("")
    var needsRefresh by mutableStateOf(false)
    val active get() = target != null
    fun open(source: String, record: String) {
        target = source to record; draft = null; error = ""; needsRefresh = false
    }
    fun close() {
        if (busy) return
        target = null; draft = null; error = ""; needsRefresh = false
    }
    fun complete() {
        target = null; draft = null; error = ""; needsRefresh = false
    }
}

internal class SharedBusinessEditDraft(preview: JSONObject) {
    var data by mutableStateOf(JSONObject(preview.toString()))
        private set
    val collectors = mutableStateListOf<SharedEditCollector>().apply {
        addAll(data.getJSONArray("collectors").asObjects().map {
            SharedEditCollector(it.getString("partner_sync_id"),it.getString("name"),
                it.getString("wechat"),it.getString("alipay"),it.getString("cash"))
        })
    }
    val partners: List<JSONObject> get() = data.getJSONArray("partners").asObjects()
    var expense by mutableStateOf(data.getString("expense"))
    var payer by mutableStateOf(data.getString("payer_sync_id"))
    var start by mutableStateOf(data.getString("start"))
    var end by mutableStateOf(data.getString("end"))
    var newCount by mutableStateOf(data.getInt("new_customer").toString())
    var oldCount by mutableStateOf(data.getInt("old_customer").toString())
    var warning by mutableStateOf("")

    // Refresh only the proof if the original source and editable baseline are unchanged.
    // Never silently rebase user-entered values onto another version.
    fun refreshProof(next: JSONObject): Boolean {
        val keys = listOf("source","recipient","original_record_id","day","device_id",
            "grant_revision","edit_revision","row_version","store_name","linked","collectors",
            "expense","payer_sync_id","start","end","new_customer","old_customer")
        if (keys.any { data.optString(it) != next.optString(it) }) return false
        if (payer.isNotBlank() && next.getJSONArray("partners").asObjects()
                .none { it.getString("partner_sync_id") == payer }) return false
        data = JSONObject(next.toString())
        return true
    }

    fun total(): BigDecimal? {
        val values = collectors.flatMap { listOf(it.wechat,it.alipay,it.cash) }
        if (!values.all(::validMoney)) return null
        return values.fold(BigDecimal.ZERO) { sum, v -> sum + BigDecimal(normalizedMoney(v)) }
    }

    fun request(): JSONObject? {
        warning = ""
        val all = collectors.flatMap { listOf(it.wechat,it.alipay,it.cash) }
        if (!(all + expense).all(::validMoney)) { warning = "金额须为非负数字，最多两位小数"; return null }
        if (collectors.any { BigDecimal(normalizedMoney(it.wechat))+BigDecimal(normalizedMoney(it.alipay))+BigDecimal(normalizedMoney(it.cash)) <= BigDecimal.ZERO }) {
            warning = "每位原收款人至少一项收入"; return null
        }
        if (BigDecimal(normalizedMoney(expense)) > BigDecimal.ZERO && payer.isBlank()) { warning = "请选择费用付款人"; return null }
        val n = newCount.ifBlank { "0" }.toIntOrNull(); val o = oldCount.ifBlank { "0" }.toIntOrNull()
        if (n == null || o == null || n < 0 || o < 0 || n.toLong()+o.toLong()>Int.MAX_VALUE) {
            warning = "客户数必须为非负整数"; return null
        }
        val hhmm = Regex("(?:[01][0-9]|2[0-3]):[0-5][0-9]")
        if (!hhmm.matches(start) || !(hhmm.matches(end) || end == "24:00") || start == end) {
            warning = "营业时间格式应为 HH:mm"; return null
        }
        val body = JSONObject()
        for (k in listOf("source","recipient","original_record_id","day","device_id","proof")) body.put(k,data.getString(k))
        for (k in listOf("grant_revision","edit_revision","row_version")) body.put(k,data.getLong(k))
        body.put("operation_id",UUID.randomUUID().toString())
            .put("collectors",JSONArray().apply { collectors.forEach { c ->
                put(JSONObject().put("partner_sync_id",c.id).put("wechat",normalizedMoney(c.wechat))
                    .put("alipay",normalizedMoney(c.alipay)).put("cash",normalizedMoney(c.cash)))
            } }).put("expense",normalizedMoney(expense)).put("payer_sync_id",payer).put("start",start).put("end",end)
            .put("new_customer",n).put("old_customer",o)
        return body
    }
}

private val InlineBlue = Color(0xFF2468A5)
private fun inlineMoney(amount: BigDecimal?): String = amount?.let {
    "¥" + it.stripTrailingZeros().toPlainString()
} ?: "—"

@Composable
internal fun SharedBusinessInlineEditor(draft: SharedBusinessEditDraft, source: String, busy: Boolean,
    canSave: Boolean, needsRefresh: Boolean, error: String, pending: Boolean,
    onRefresh: () -> Unit, onClose: () -> Unit, onSave: (JSONObject) -> Unit) {
    var menu by remember(draft) { mutableStateOf(false) }
    val unlocked = !busy && !pending
    val partners = draft.partners
    val data = draft.data
    LaunchedEffect(unlocked) { if (!unlocked) menu = false }
    Surface(color = Color(0xFFEAF3FF), shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 9.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("共享 · 来源：$source", color = InlineBlue, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f))
                Text("正在编辑", color = InlineBlue, style = MaterialTheme.typography.labelSmall)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom) {
                CompactReadOnlyField("位置", data.getString("store_name"), Modifier.weight(1.45f))
                if (unlocked) {
                    StoreTimePickerField("开始", draft.start, false, Modifier.weight(0.9f), compact = true) { if (unlocked) draft.start = it }
                    StoreTimePickerField("结束", draft.end, true, Modifier.weight(0.9f), compact = true) { if (unlocked) draft.end = it }
                } else {
                    CompactReadOnlyField("开始",draft.start,Modifier.weight(0.9f))
                    CompactReadOnlyField("结束",draft.end,Modifier.weight(0.9f))
                }
            }
            draft.collectors.forEachIndexed { i, c ->
                key(c.id) {
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFF8FAF9)),
                        modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(horizontal = 7.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.Bottom) {
                                CompactReadOnlyField("收款人", c.name, Modifier.weight(1.25f))
                                InlineMoneyField("微信",c.wechat,Modifier.weight(1f),unlocked) { draft.collectors[i] = draft.collectors[i].copy(wechat=it) }
                                InlineMoneyField("支付宝",c.alipay,Modifier.weight(1f),unlocked) { draft.collectors[i] = draft.collectors[i].copy(alipay=it) }
                                InlineMoneyField("现金",c.cash,Modifier.weight(1f),unlocked) { draft.collectors[i] = draft.collectors[i].copy(cash=it) }
                            }
                            if (data.optBoolean("linked")) Text("凌晨收款：系统核对原自然日来源，保留原凌晨金额",
                                style = MaterialTheme.typography.labelSmall, color = InlineBlue)
                        }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom) {
                InlineMoneyField("日常开销",draft.expense,Modifier.weight(1f),unlocked) { draft.expense=it }
                val payerName = partners.firstOrNull { it.getString("partner_sync_id")==draft.payer }?.getString("name") ?: "未指定"
                Box(Modifier.weight(1f)) {
                    if (unlocked) {
                        CompactSelectButton("费用付款人",payerName,Modifier.fillMaxWidth(),controlHeightDp=36) { menu = true }
                        DropdownMenu(expanded=menu,onDismissRequest={menu=false}) {
                            DropdownMenuItem(text={Text("未指定")},onClick={draft.payer="";menu=false})
                            partners.forEach { p -> DropdownMenuItem(text={Text(p.getString("name"))},
                                onClick={draft.payer=p.getString("partner_sync_id");menu=false}) }
                        }
                    } else CompactReadOnlyField("费用付款人",payerName,Modifier.fillMaxWidth())
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (unlocked) {
                    CompactIntegerField("新客",draft.newCount,{draft.newCount=it},Modifier.weight(1f),nextField=true)
                    CompactIntegerField("老客",draft.oldCount,{draft.oldCount=it},Modifier.weight(1f),nextField=true)
                } else {
                    CompactReadOnlyField("新客",draft.newCount,Modifier.weight(1f))
                    CompactReadOnlyField("老客",draft.oldCount,Modifier.weight(1f))
                }
                val customers = runCatching { Math.addExact(draft.newCount.ifBlank { "0" }.toInt(),draft.oldCount.ifBlank { "0" }.toInt()) }.getOrNull()
                CompactReadOnlyField("客户合计",customers?.toString() ?: "—",Modifier.weight(1.15f))
            }
            Surface(color = Color(0xFFDCEBFA), shape = RoundedCornerShape(9.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(10.dp)) {
                    Text("共享营业额", color=InlineBlue,style=MaterialTheme.typography.labelSmall)
                    Text(inlineMoney(draft.total()),color=InlineBlue,fontWeight=FontWeight.Bold,style=MaterialTheme.typography.titleLarge)
                }
            }
            if (draft.warning.isNotBlank()) Text(draft.warning,color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)
            if (error.isNotBlank()) Text(error,color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)
            if (pending) Text("已保留原请求，请先核对结果或重试原请求。",style=MaterialTheme.typography.labelSmall)
            if (needsRefresh && !pending) TextButton(enabled=!busy,onClick=onRefresh) { Text("重新核对原记录（保留输入）") }
            Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                OutlinedButton(enabled=!busy,onClick=onClose,modifier=Modifier.weight(1f).height(44.dp),
                    contentPadding=PaddingValues(4.dp)) { Text("取消编辑") }
                Button(enabled=unlocked && canSave && !needsRefresh,onClick={draft.request()?.let(onSave)},
                    modifier=Modifier.weight(2f).height(44.dp),colors=ButtonDefaults.buttonColors(containerColor=InlineBlue)) {
                    Text(if (busy) "保存中…" else "保存共享修改")
                }
            }
            Text("修改来源账本原记录，不参与本人结算。",style=MaterialTheme.typography.labelSmall,color=InlineBlue)
        }
    }
}

@Composable private fun InlineMoneyField(label:String,value:String,modifier:Modifier,enabled:Boolean,onChange:(String)->Unit) {
    if (enabled) CompactNumberField(label,value,onChange,modifier,nextField=true)
    else CompactReadOnlyField(label,value,modifier)
}

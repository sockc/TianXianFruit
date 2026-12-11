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
import java.time.LocalDate
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import com.tianxian.fruit.sync.SharedBusinessOvernightPolicy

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
// Display only: preserve exact nonzero cents and never normalize active user input.
internal fun sharedMoneyInput(raw: String): String = if (raw.isBlank()) raw else
    runCatching { BigDecimal(raw).stripTrailingZeros().toPlainString() }.getOrDefault(raw)
private fun validMoney(text: String): Boolean = runCatching {
    val value = normalizedMoney(text)
    require(value.matches(Regex("[0-9]{1,7}(?:\\.[0-9]{1,2})?")))
    BigDecimal(value) <= BigDecimal("1000000.00")
}.getOrDefault(false)

private val sharedChannels = listOf("wechat","alipay","cash")

internal class SharedMorningDraft(private val original: JSONObject, val editable:Boolean, val reason:String) {
    val values = mutableStateListOf<String>().apply {
        addAll(sharedChannels.map { if (original.getBoolean(it+"_recorded")) sharedMoneyInput(original.getString(it)) else "" })
    }
    fun valid() = values.all(::validMoney)
    fun amounts(): List<BigDecimal> = values.map { BigDecimal(normalizedMoney(it)) }
    fun changed(): Boolean = valid() && sharedChannels.indices.any { i ->
        values[i].isNotBlank()!=original.getBoolean(sharedChannels[i]+"_recorded") ||
            amounts()[i].compareTo(BigDecimal(original.getString(sharedChannels[i])))!=0
    }
    fun payload(): JSONObject = JSONObject().apply {
        sharedChannels.forEachIndexed { i,k ->
            put(k,normalizedMoney(values[i]))
            put(k+"_recorded",values[i].isNotBlank())
        }
    }
}

internal class SharedOvernightDraft(val original:JSONObject) {
    val id = original.getString("partner_sync_id")
    private val originalFlags = sharedChannels.map { original.getBoolean("deduct_"+it) }
    val flags = mutableStateListOf<Boolean>().apply { addAll(originalFlags) }
    val deductionEditable = original.optBoolean("deduction_editable",false)
    val previous = SharedMorningDraft(original.getJSONObject("previous"),original.getBoolean("previous_editable"),original.optString("previous_reason"))
    val following = SharedMorningDraft(original.getJSONObject("following"),original.getBoolean("following_editable"),original.optString("following_reason"))
    fun net(c:SharedEditCollector):List<BigDecimal>? {
        val raw=listOf(c.wechat,c.alipay,c.cash)
        if (!raw.all(::validMoney) || !previous.valid() || !following.valid()) return null
        return SharedBusinessOvernightPolicy.adjusted(raw.map { BigDecimal(normalizedMoney(it)) },previous.amounts(),following.amounts(),flags)
    }
    // SnapshotStateList is a state container, not a reliable structural equality operand.
    // Compare actual channel values; unchanged flags must never create an overnight request.
    private fun flagsChanged(): Boolean = sharedChannels.indices.any { i -> flags[i] != originalFlags[i] }
    fun changed() = previous.changed() || following.changed() || flagsChanged()
    fun change(c:SharedEditCollector):JSONObject = JSONObject().apply {
        check(changed()) { "未指定凌晨修改内容" }
        put("partner_sync_id",id)
        put("previous_revision",original.getLong("previous_revision"))
        put("following_revision",original.getLong("following_revision"))
        put("wechat",normalizedMoney(c.wechat));put("alipay",normalizedMoney(c.alipay));put("cash",normalizedMoney(c.cash))
        if (previous.changed()) { require(previous.editable);put("previous",previous.payload()) }
        if (following.changed()) { require(following.editable);put("following",following.payload()) }
        sharedChannels.forEachIndexed { i,k ->
            if (flags[i]!=originalFlags[i]) { require(deductionEditable);put("deduct_"+k,flags[i]) }
        }
    }
}

/** Editor state belongs to the business page, not a lazy list item. */
internal class SharedBusinessInlineGate {
    var target by mutableStateOf<Pair<String,String>?>(null)
    var draft by mutableStateOf<SharedBusinessEditDraft?>(null)
    var busy by mutableStateOf(false)
    var error by mutableStateOf("")
    var needsRefresh by mutableStateOf(false)
    var overnightOnly by mutableStateOf(false)
        private set
    val active get() = target != null
    fun open(source: String, record: String, nightOnly: Boolean = false) {
        target = source to record; draft = null; error = ""; needsRefresh = false; overnightOnly = nightOnly
    }
    fun close() {
        if (busy) return
        target = null; draft = null; error = ""; needsRefresh = false; overnightOnly = false
    }
    fun complete() {
        target = null; draft = null; error = ""; needsRefresh = false; overnightOnly = false
    }
}

internal class SharedBusinessEditDraft(preview: JSONObject) {
    var data by mutableStateOf(JSONObject(preview.toString()))
        private set
    // V105 returns no overnight array. Keep its original net-input contract.
    // V106 returns verified natural-day rows, so the same compact controls accept raw receipts.
    private val overnightRows = data.optJSONArray("overnight")?.asObjects().orEmpty()
    val overnight = overnightRows.associate { it.getString("partner_sync_id") to SharedOvernightDraft(it) }
    val collectors = mutableStateListOf<SharedEditCollector>().apply {
        addAll(data.getJSONArray("collectors").asObjects().map {
            val id=it.getString("partner_sync_id")
            val raw=overnight[id]?.original ?: it
            val c=SharedEditCollector(id,it.getString("name"),sharedMoneyInput(raw.getString("wechat")),sharedMoneyInput(raw.getString("alipay")),sharedMoneyInput(raw.getString("cash")))
            if (overnight.containsKey(id)) {
                val net=overnight.getValue(id).net(c)
                require(net!=null && net.indices.all { i -> net[i].compareTo(BigDecimal(it.getString(sharedChannels[i])))==0 }) {
                    "凌晨来源与原营业金额不一致"
                }
            }
            c
        })
    }
    init {
        require(overnightRows.size==overnight.size)
        require(overnight.isEmpty() || (data.optBoolean("linked") && overnight.keys==collectors.map { it.id }.toSet()))
    }
    val overnightOnly: Boolean get() = data.optBoolean("overnight_only",false)
    val partners: List<JSONObject> get() = data.getJSONArray("partners").asObjects()
    var expense by mutableStateOf(sharedMoneyInput(data.getString("expense")))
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
            "grant_revision","edit_revision","row_version","store_name","linked","collectors","day_clock",
            "expense","payer_sync_id","start","end","new_customer","old_customer","overnight","overnight_only")
        if (keys.any { data.optString(it) != next.optString(it) }) return false
        if (payer.isNotBlank() && next.getJSONArray("partners").asObjects()
                .none { it.getString("partner_sync_id") == payer }) return false
        data = JSONObject(next.toString())
        return true
    }

    fun net(c:SharedEditCollector):List<BigDecimal>? {
        val morning=overnight[c.id]
        if (morning!=null) return morning.net(c)
        val values=listOf(c.wechat,c.alipay,c.cash)
        return if (values.all(::validMoney)) values.map { BigDecimal(normalizedMoney(it)) } else null
    }
    fun total(): BigDecimal? {
        val rows=collectors.map { net(it) ?: return null }
        return rows.flatten().fold(BigDecimal.ZERO) { sum,v -> sum+v }
    }

    fun request(): JSONObject? {
        warning = ""
        val all = collectors.flatMap { listOf(it.wechat,it.alipay,it.cash) }
        if (!(all + expense).all(::validMoney)) { warning = "金额须为非负数字，最多两位小数"; return null }
        val adjusted=collectors.map { c ->
            val values=net(c)
            if (values==null) { warning="请检查凌晨金额及扣减，调整后收入不得为负"; return null }
            if (values.reduce(BigDecimal::add)<=BigDecimal.ZERO) { warning="每位原收款人至少一项收入";return null }
            if (!values.all { validMoney(it.toPlainString()) }) { warning="调整后金额超出范围";return null }
            c.copy(wechat=values[0].toPlainString(),alipay=values[1].toPlainString(),cash=values[2].toPlainString())
        }
        if (overnight.values.any { (!it.previous.editable && it.previous.changed()) || (!it.following.editable && it.following.changed()) }) {
            warning="凌晨来源受到保护，不能保存修改";return null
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
        if (data.has("day_clock")) body.put("day_clock",data.getString("day_clock"))
        body.put("operation_id",UUID.randomUUID().toString())
            .put("collectors",JSONArray().apply { adjusted.forEach { c ->
                put(JSONObject().put("partner_sync_id",c.id).put("wechat",normalizedMoney(c.wechat))
                    .put("alipay",normalizedMoney(c.alipay)).put("cash",normalizedMoney(c.cash)))
            } }).put("expense",normalizedMoney(expense)).put("payer_sync_id",payer).put("start",start).put("end",end)
            .put("new_customer",n).put("old_customer",o)
        val changes=collectors.mapNotNull { c -> overnight[c.id]?.takeIf { it.changed() }?.change(c) }
        if (overnightOnly && changes.isEmpty()) { warning="请先修改昨夜凌晨收款";return null }
        if (changes.isNotEmpty()) body.put("overnight_changes",JSONArray().apply { changes.forEach { put(it) } })
        if (overnightOnly) body.put("overnight_only",true)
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
    onRefresh: () -> Unit, onClose: () -> Unit, onSave: (JSONObject) -> Unit,
    showIncludeControl:Boolean=false, includeConfirmed:Boolean=false,
    includeEnabled:Boolean=false, includeHint:String="", onIncludeChange:(Boolean)->Unit={}) {
    var menu by remember(draft) { mutableStateOf(false) }
    val unlocked = !busy && !pending
    val ordinaryUnlocked = unlocked && !draft.overnightOnly
    val partners = draft.partners
    val data = draft.data
    LaunchedEffect(unlocked) { if (!unlocked) menu = false }
    Surface(color = Color(0xFFEAF3FF), shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("编辑来源营业 · $source", color = InlineBlue, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f))
                if(draft.overnightOnly) Text("补录昨夜凌晨", color = InlineBlue, style = MaterialTheme.typography.labelSmall)
            }
            if (draft.overnightOnly) Text("归属营业日：${data.getString("day")} · 仅可登记凌晨，其他字段只读。",
                color=InlineBlue,style=MaterialTheme.typography.labelSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom) {
                CompactReadOnlyField("位置", data.getString("store_name"), Modifier.weight(1.45f))
                if (ordinaryUnlocked) {
                    StoreTimePickerField("开始", draft.start, false, Modifier.weight(0.9f), compact = true) { if (ordinaryUnlocked) draft.start = it }
                    StoreTimePickerField("结束", draft.end, true, Modifier.weight(0.9f), compact = true) { if (ordinaryUnlocked) draft.end = it }
                } else {
                    CompactReadOnlyField("开始",draft.start,Modifier.weight(0.9f))
                    CompactReadOnlyField("结束",draft.end,Modifier.weight(0.9f))
                }
                // Independent reference of the saved source; no invented removal write.
                if(showIncludeControl && !draft.overnightOnly)
                    BusinessRecordVisibilityToggle(includeConfirmed,includeEnabled && !includeConfirmed && unlocked,
                        pendingLabel="计入",onChange={ if(it) onIncludeChange(true) })
            }
            if(showIncludeControl && !draft.overnightOnly && includeHint.isNotBlank())
                Text(includeHint,style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
            draft.collectors.forEachIndexed { i, c ->
                key(c.id) {
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFF8FAF9)),
                        modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(horizontal = 7.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.Bottom) {
                                CompactReadOnlyField("收款人", c.name, Modifier.weight(1.25f))
                                InlineMoneyField("微信",c.wechat,Modifier.weight(1f),ordinaryUnlocked) { draft.collectors[i] = draft.collectors[i].copy(wechat=it) }
                                InlineMoneyField("支付宝",c.alipay,Modifier.weight(1f),ordinaryUnlocked) { draft.collectors[i] = draft.collectors[i].copy(alipay=it) }
                                InlineMoneyField("现金",c.cash,Modifier.weight(1f),ordinaryUnlocked) { draft.collectors[i] = draft.collectors[i].copy(cash=it) }
                            }
                            val morning=draft.overnight[c.id]
                            if (morning!=null) {
                                SharedCompactOvernightRows(morning,data.getString("day"),unlocked)
                            } else {
                                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(5.dp),
                                    verticalAlignment=Alignment.CenterVertically) {
                                    Text("凌晨收款",Modifier.weight(1.25f),fontSize=9.sp,color=Color.Gray,maxLines=1)
                                    repeat(3) { Column(Modifier.weight(1f)) { OvernightAmountNumber(null,false) {} } }
                                }
                                Text("原记录未提供可信自然日来源，凌晨金额暂不可修改。",
                                    style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom) {
                InlineMoneyField("日常开销",draft.expense,Modifier.weight(1f),ordinaryUnlocked) { draft.expense=it }
                val payerName = partners.firstOrNull { it.getString("partner_sync_id")==draft.payer }?.getString("name") ?: "未指定"
                Box(Modifier.weight(1f)) {
                    if (ordinaryUnlocked) {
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
                if (ordinaryUnlocked) {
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
                Row(Modifier.fillMaxWidth().padding(horizontal=10.dp,vertical=6.dp),verticalAlignment=Alignment.CenterVertically) {
                    Text("营业额", color=InlineBlue,style=MaterialTheme.typography.labelSmall,modifier=Modifier.weight(1f))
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
                    Text(if (busy) "保存中…" else if (draft.overnightOnly) "保存凌晨收款" else "保存共享修改")
                }
            }
        }
    }
}

@Composable private fun InlineMoneyField(label:String,value:String,modifier:Modifier,enabled:Boolean,onChange:(String)->Unit) {
    if (enabled) CompactNumberField(label,value,onChange,modifier,nextField=true)
    else CompactReadOnlyField(label,value,modifier)
}


/** Shared amounts use the same local visual controls, never the local draft store. */
@Composable private fun SharedCompactOvernightRows(morning:SharedOvernightDraft, day:String, unlocked:Boolean) {
    val nextDay=LocalDate.parse(day).plusDays(1)
    val today=LocalDate.now(java.time.ZoneId.of("Asia/Shanghai"))
    val canEdit=unlocked && morning.following.editable && !nextDay.isAfter(today)
    var selected by remember(morning) { mutableIntStateOf(-1) }
    var input by remember(morning) { mutableStateOf("") }
    var error by remember(morning) { mutableStateOf("") }
    if (morning.previous.values.any { (it.toDoubleOrNull() ?: 0.0)>0.005 }) {
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(5.dp),
            verticalAlignment=Alignment.CenterVertically) {
            Text("昨日凌晨",Modifier.weight(1.25f),fontSize=9.sp,color=Color.DarkGray,maxLines=1)
            repeat(3) { i -> Column(Modifier.weight(1f)) {
                OvernightYesterdayNumber(morning.previous.values[i].toDoubleOrNull(),
                    morning.flags[i],enabled=unlocked && morning.deductionEditable,
                    onToggle={ morning.flags[i]=!morning.flags[i] })
            } }
        }
    }
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(5.dp),
        verticalAlignment=Alignment.CenterVertically) {
        Text("凌晨收款",Modifier.weight(1.25f),fontSize=9.sp,color=Color.Gray,maxLines=1)
        repeat(3) { i -> Column(Modifier.weight(1f)) {
            OvernightAmountNumber(morning.following.values[i].toDoubleOrNull(),canEdit) {
                selected=i;input=morning.following.values[i];error=""
            }
        } }
    }
    if (selected>=0 && unlocked) {
        val index=selected
        AlertDialog(onDismissRequest={selected=-1},
            title={Text("修改凌晨${listOf("微信","支付宝","现金")[index]}收款")},
            text={Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                Text("$nextDay 凌晨收款，归属 $day 营业；0表示已确认没有收款，留空表示未登记。",
                    style=MaterialTheme.typography.bodySmall)
                OutlinedTextField(input,{input=it},singleLine=true,label={Text("凌晨金额（元）")},
                    keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal))
                if(error.isNotBlank()) Text(error,color=MaterialTheme.colorScheme.error)
            }},
            confirmButton={TextButton(enabled=canEdit,onClick={
                if (!validMoney(input)) error="金额格式不正确"
                else { morning.following.values[index]=input;selected=-1 }
            }) { Text("保存") }},
            dismissButton={TextButton(onClick={selected=-1}) { Text("取消") }})
    }
    // Future morning is a normal state, not a failure of ordinary receipt editing.
    if (!morning.following.editable && !nextDay.isAfter(today))
        Text(morning.following.reason.ifBlank { "该凌晨来源暂不可修改" },
            style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.error)
}

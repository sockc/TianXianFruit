package com.tianxian.fruit.ui

import android.content.Context
import android.util.AtomicFile
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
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

private data class EditCollector(val id: String, val name: String, val wechat: String,
    val alipay: String, val cash: String)
private fun JSONArray.asObjects() = (0 until length()).map { getJSONObject(it) }
private fun validMoney(text: String): Boolean = runCatching {
    require(text.matches(Regex("[0-9]{1,7}(?:\\.[0-9]{1,2})?")))
    BigDecimal(text) <= BigDecimal("1000000.00")
}.getOrDefault(false)

@Composable internal fun SharedBusinessEditDialog(data: JSONObject, busy: Boolean, error: String,
    onClose: () -> Unit, onSave: (JSONObject) -> Unit) {
    val collectors = remember(data) { mutableStateListOf<EditCollector>().apply {
        addAll(data.getJSONArray("collectors").asObjects().map {
            EditCollector(it.getString("partner_sync_id"),it.getString("name"),
                it.getString("wechat"),it.getString("alipay"),it.getString("cash"))
        })
    } }
    val partners = remember(data) { data.getJSONArray("partners").asObjects() }
    var expense by remember(data) { mutableStateOf(data.getString("expense")) }
    var payer by remember(data) { mutableStateOf(data.getString("payer_sync_id")) }
    var start by remember(data) { mutableStateOf(data.getString("start")) }
    var end by remember(data) { mutableStateOf(data.getString("end")) }
    var newCount by remember(data) { mutableStateOf(data.getInt("new_customer").toString()) }
    var oldCount by remember(data) { mutableStateOf(data.getInt("old_customer").toString()) }
    var menu by remember { mutableStateOf(false) }
    var warning by remember { mutableStateOf("") }
    fun submit() {
        val all = collectors.flatMap { listOf(it.wechat,it.alipay,it.cash) }
        if (!(all + expense).all(::validMoney)) { warning = "金额须为非负数字，最多两位小数"; return }
        if (collectors.any { BigDecimal(it.wechat)+BigDecimal(it.alipay)+BigDecimal(it.cash) <= BigDecimal.ZERO }) {
            warning = "每位原收款人至少一项收入"; return
        }
        if (BigDecimal(expense)>BigDecimal.ZERO && payer.isBlank()) { warning = "请选择费用付款人"; return }
        val n = newCount.toIntOrNull(); val o = oldCount.toIntOrNull()
        if (n == null || o == null || n < 0 || o < 0 || n.toLong()+o.toLong()>Int.MAX_VALUE) {
            warning = "客户数必须为非负整数"; return
        }
        val hhmm = Regex("(?:[01][0-9]|2[0-3]):[0-5][0-9]")
        if (!hhmm.matches(start) || !(hhmm.matches(end) || end == "24:00") || start == end) {
            warning = "营业时间格式应为 HH:mm"; return
        }
        val body = JSONObject()
        for (k in listOf("source","recipient","original_record_id","day","device_id","proof")) body.put(k,data.getString(k))
        for (k in listOf("grant_revision","edit_revision","row_version")) body.put(k,data.getLong(k))
        body.put("operation_id",UUID.randomUUID().toString())
            .put("collectors",JSONArray().apply { collectors.forEach { c ->
                put(JSONObject().put("partner_sync_id",c.id).put("wechat",c.wechat).put("alipay",c.alipay).put("cash",c.cash))
            } }).put("expense",expense).put("payer_sync_id",payer).put("start",start).put("end",end)
            .put("new_customer",n).put("old_customer",o)
        onSave(body)
    }
    AlertDialog(onDismissRequest = { if (!busy) onClose() }, title = { Text("修改对方营业 · ${data.getString("store_name")}") },
        text = {
            Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("修改来源账本原记录，不计入本人结算。", style = MaterialTheme.typography.labelSmall)
                if (data.optBoolean("linked")) Text("显示扣除/加入凌晨后的净收入，系统保持原凌晨收款并核对自然日来源。",
                    style = MaterialTheme.typography.labelSmall)
                collectors.forEachIndexed { i, c ->
                    Text(c.name, fontWeight = FontWeight.Medium)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        EditNumber(c.wechat,"微信",Modifier.weight(1f),busy) { collectors[i] = collectors[i].copy(wechat=it) }
                        EditNumber(c.alipay,"支付宝",Modifier.weight(1f),busy) { collectors[i] = collectors[i].copy(alipay=it) }
                        EditNumber(c.cash,"现金",Modifier.weight(1f),busy) { collectors[i] = collectors[i].copy(cash=it) }
                    }
                }
                EditNumber(expense,"日常开销",Modifier.fillMaxWidth(),busy) { expense=it }
                Box {
                    OutlinedButton(enabled = !busy,onClick = { menu=true }) {
                        Text("费用付款人：" + (partners.firstOrNull { it.getString("partner_sync_id")==payer }?.getString("name") ?: "未指定"))
                    }
                    DropdownMenu(expanded=menu,onDismissRequest={menu=false}) {
                        DropdownMenuItem(text={Text("未指定")},onClick={payer="";menu=false})
                        partners.forEach { p -> DropdownMenuItem(text={Text(p.getString("name"))},onClick={payer=p.getString("partner_sync_id");menu=false}) }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(start,{start=it},Modifier.weight(1f),label={Text("开始")},singleLine=true,enabled=!busy)
                    OutlinedTextField(end,{end=it},Modifier.weight(1f),label={Text("结束")},singleLine=true,enabled=!busy)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    EditNumber(newCount,"新客",Modifier.weight(1f),busy,true) { newCount=it }
                    EditNumber(oldCount,"老客",Modifier.weight(1f),busy,true) { oldCount=it }
                }
                if (warning.isNotBlank()) Text(warning,color=MaterialTheme.colorScheme.error)
                if (error.isNotBlank()) Text(error,color=MaterialTheme.colorScheme.error)
            }
        },confirmButton={TextButton(enabled=!busy,onClick=::submit) { Text(if (busy) "保存中…" else "保存修改") }},
        dismissButton={TextButton(enabled=!busy,onClick=onClose) { Text("取消") }})
}
@Composable private fun EditNumber(value: String,label: String,modifier: Modifier,busy: Boolean,integer:Boolean=false,onChange:(String)->Unit) {
    OutlinedTextField(value,onChange,modifier,label={Text(label)},singleLine=true,enabled=!busy,
        keyboardOptions=KeyboardOptions(keyboardType=if(integer) KeyboardType.Number else KeyboardType.Decimal))
}

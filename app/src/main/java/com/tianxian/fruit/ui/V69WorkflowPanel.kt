package com.tianxian.fruit.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.tianxian.fruit.sync.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

private data class Choice(val id: String,val label: String)
private fun JSONObject.rows(key: String): List<JSONObject> = getJSONArray(key).let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
private fun JSONObject.choices(key: String): List<Choice> = rows(key).map { Choice(it.getString("sync_id"),it.getString("name")) }
private data class BuyDraft(val fruit: String = "",val plan: String = "",val unit: String = "件",
                            val qty: String = "1",val price: String = "0",val weight: String = "0",val estimate: String = "0")
private data class CollectorDraft(val partner: String = "",val wechat: String = "0",val alipay: String = "0",val cash: String = "0",
                                  val following: Boolean = false,val nextWechat: String = "0",val nextAlipay: String = "0",val nextCash: String = "0")

/** One integrated test-ledger business area, no legacy SQLite or generic push. */
@Composable
fun V69WorkflowPanel(book: LedgerBook, date: String, cloud: CloudSyncManager, busy: Boolean, journalReady: Boolean,
                     pendingDaily: String?, pendingWork: String?, onBusy: (Boolean)->Unit, onChanged: ()->Unit) {
    val scope = rememberCoroutineScope()
    var context by remember(book.id,date) { mutableStateOf<JSONObject?>(null) }
    var kind by remember(book.id,date) { mutableStateOf("purchase") }
    var buyer by remember(book.id,date) { mutableStateOf("") }
    var store by remember(book.id,date) { mutableStateOf("") }
    var payer by remember(book.id,date) { mutableStateOf("") }
    var expense by remember(book.id,date) { mutableStateOf("0") }
    var opening by remember(book.id,date) { mutableStateOf("0") }
    var closing by remember(book.id,date) { mutableStateOf("0") }
    var start by remember(book.id,date) { mutableStateOf("16:00") }
    var end by remember(book.id,date) { mutableStateOf("23:59") }
    var transfer by remember(book.id,date) { mutableStateOf("") }
    var target by remember(book.id,date) { mutableStateOf("") }
    var remark by remember(book.id,date) { mutableStateOf("") }
    var buys by remember(book.id,date) { mutableStateOf(listOf(BuyDraft())) }
    var collectors by remember(book.id,date) { mutableStateOf(listOf(CollectorDraft())) }
    var prepared by remember(book.id,date) { mutableStateOf<V69PreparedWorkflow?>(null) }
    var confirm by remember(book.id,date) { mutableStateOf(false) }
    var retry by remember(book.id,date) { mutableStateOf(false) }
    var message by remember(book.id,date) { mutableStateOf("") }
    val canEdit = !busy && journalReady && pendingDaily == null && pendingWork == null
    val kinds = listOf(Choice("purchase","普通采购"),Choice("pending","新增待采购"),Choice("complete_plan","完成计划采购"),
        Choice("business","营业收款"),Choice("transfer","实际转账登记"))
    fun task(block: suspend ()->Unit) {
        if (busy) return
        onBusy(true); message = ""
        scope.launch {
            try { block() }
            catch(e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                message = e.message ?: "原操作结果未知，请核对"
            } finally { onBusy(false) }
        }
    }
    fun clearPreview() { prepared = null; confirm = false }
    fun changeBuy(index: Int, value: BuyDraft) { buys = buys.mapIndexed { i,r -> if(i==index) value else r }; clearPreview() }
    fun changeCollector(index: Int, value: CollectorDraft) { collectors = collectors.mapIndexed { i,r -> if(i==index) value else r }; clearPreview() }
    fun makeIntent(): JSONObject {
        return when(kind) {
            "purchase","pending","complete_plan" -> {
                check(buyer.isNotBlank() && buys.all { it.fruit.isNotBlank() && (kind!="complete_plan" || it.plan.isNotBlank()) }) { "请选择采购人及商品/计划" }
                val lines = JSONArray()
                buys.forEach { r -> lines.put(JSONObject().put("fruit_sync_id",r.fruit).put("unit",r.unit)
                    .put("quantity",r.qty).put("unit_price",r.price).put("unit_weight_jin",r.weight)
                    .put("estimated_amount",r.estimate).put("plan_item_sync_id",if (kind=="complete_plan") r.plan else JSONObject.NULL)) }
                JSONObject().put("kind",kind).put("buyer_sync_id",buyer).put("lines",lines).put("remark",remark)
            }
            "business" -> {
                check(store.isNotBlank() && collectors.all { it.partner.isNotBlank() }) { "请选择位置和收款人" }
                val rows = JSONArray()
                collectors.forEach { r ->
                    val row = JSONObject().put("partner_sync_id",r.partner).put("wechat",r.wechat).put("alipay",r.alipay).put("cash",r.cash)
                    if(r.following) row.put("following",JSONObject().put("wechat",r.nextWechat).put("alipay",r.nextAlipay).put("cash",r.nextCash)
                        .put("wechat_recorded",true).put("alipay_recorded",true).put("cash_recorded",true))
                    rows.put(row)
                }
                JSONObject().put("kind",kind).put("store_sync_id",store).put("collectors",rows)
                    .put("actual_start_time",start).put("actual_end_time",end).put("expense",expense)
                    .put("expense_payer_sync_id",payer.takeIf { it.isNotBlank() } ?: JSONObject.NULL)
                    .put("opening_stock_value",opening).put("stock_left_value",closing)
            }
            else -> {
                check(transfer.isNotBlank()) { "请选择原转账" }
                JSONObject().put("kind",kind).put("transfer_sync_id",transfer).put("target_settled_amount",target)
            }
        }
    }
    HorizontalDivider()
    Text("采购 · 营业 · 转账",style=MaterialTheme.typography.titleMedium)
    if(pendingWork!=null) {
        Text("原业务待核对："+pendingWork,color=MaterialTheme.colorScheme.error)
        Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            OutlinedButton(onClick={ task {
                try { message=withContext(Dispatchers.IO){cloud.recoverV69Work(book,false)} }
                finally { context=null; clearPreview(); onChanged() }
            } },enabled=!busy && journalReady) { Text("查询原操作") }
            OutlinedButton(onClick={retry=true},enabled=!busy && journalReady) { Text("按原请求重试") }
        }
    }
    OutlinedButton(onClick={task {
        context=withContext(Dispatchers.IO){cloud.readV69WorkContext(book,date)}
        clearPreview()
    }},enabled=canEdit && V69ReadOnlyPolicy.validDay(date),modifier=Modifier.fillMaxWidth()) { Text("读取当日业务资料") }
    val ctx = context
    if(ctx!=null && ctx.getString("date")==date) {
        if(!ctx.getBoolean("write_enabled")) Text("日期规则写入开关关闭，仅可查看资料。")
        V69Pick("业务类型",kinds,kind,canEdit) { kind=it; buys=listOf(BuyDraft()); collectors=listOf(CollectorDraft()); clearPreview() }
        val people=ctx.choices("partners")
        val products=ctx.choices("products").filter { it.label!="总价" }
        val editable=canEdit && ctx.getBoolean("write_enabled")
        when(kind) {
            "purchase","pending","complete_plan" -> {
                V69Pick("采购人",people,buyer,editable){buyer=it;clearPreview()}
                buys.forEachIndexed { index,row ->
                    key(index) {
                        if(kind=="complete_plan") {
                            val plans=ctx.rows("pending")
                            V69Pick("待采购商品 "+(index+1),plans.map { Choice(it.getString("sync_id"),
                                it.getString("name")+" "+it.getString("quantity")+it.getString("unit")+" "+it.getString("buyer_name")) },row.plan,editable) { sid ->
                                val p=plans.first { it.getString("sync_id")==sid }
                                changeBuy(index,row.copy(plan=sid,fruit=p.getString("fruit_sync_id"),unit=p.getString("unit"),
                                    qty=p.getString("quantity"),weight=p.getString("unit_weight_jin")))
                            }
                        } else V69Pick("商品 "+(index+1),products,row.fruit,editable){changeBuy(index,row.copy(fruit=it))}
                        if(kind!="complete_plan") V69Field("单位",row.unit,editable){changeBuy(index,row.copy(unit=it))}
                        V69Field("数量",row.qty,editable){changeBuy(index,row.copy(qty=it))}
                        if(kind=="pending") V69Field("预计金额",row.estimate,editable){changeBuy(index,row.copy(estimate=it))}
                        else V69Field("单价",row.price,editable){changeBuy(index,row.copy(price=it))}
                        V69Field("每件重量（斤）",row.weight,editable){changeBuy(index,row.copy(weight=it))}
                        if(buys.size>1) TextButton(onClick={buys=buys.filterIndexed{i,_->i!=index};clearPreview()},enabled=editable){Text("删除此行")}
                        HorizontalDivider()
                    }
                }
                TextButton(onClick={buys=buys+BuyDraft();clearPreview()},enabled=editable && buys.size<30){Text("＋ 添加商品")}
                V69Field("备注",remark,editable){remark=it;clearPreview()}
            }
            "business" -> {
                V69Pick("位置",ctx.choices("stores"),store,editable){store=it;clearPreview()}
                Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(start,{start=it;clearPreview()},label={Text("开始")},singleLine=true,enabled=editable,modifier=Modifier.weight(1f))
                    OutlinedTextField(end,{end=it;clearPreview()},label={Text("结束")},singleLine=true,enabled=editable,modifier=Modifier.weight(1f))
                }
                collectors.forEachIndexed { index,row ->
                    key(index) {
                        val sources=ctx.rows("natural")
                        V69Pick("收款人 "+(index+1),people.filter { c -> sources.any { it.getString("partner_sync_id")==c.id && !it.getBoolean("already_used") } },row.partner,editable) {
                            changeCollector(index,CollectorDraft(partner=it))
                        }
                        val n=sources.firstOrNull { it.getString("partner_sync_id")==row.partner }
                        if(n!=null) {
                            val p=n.getJSONArray("previous"); val f=n.getJSONArray("following")
                            Text("前日凌晨（自动扣减）：微信 "+p.getString(0)+" / 支付宝 "+p.getString(1)+" / 现金 "+p.getString(2),style=MaterialTheme.typography.bodySmall)
                            Text("本日凌晨原值：微信 "+f.getString(0)+" / 支付宝 "+f.getString(1)+" / 现金 "+f.getString(2),style=MaterialTheme.typography.bodySmall)
                        }
                        V69Field("自然日微信",row.wechat,editable){changeCollector(index,row.copy(wechat=it))}
                        V69Field("自然日支付宝",row.alipay,editable){changeCollector(index,row.copy(alipay=it))}
                        V69Field("自然日现金",row.cash,editable){changeCollector(index,row.copy(cash=it))}
                        Row { Checkbox(row.following,{checked->
                            val f=n?.getJSONArray("following")
                            changeCollector(index,row.copy(following=checked,nextWechat=f?.getString(0)?:"0",nextAlipay=f?.getString(1)?:"0",nextCash=f?.getString(2)?:"0"))
                        },enabled=editable);Text("录入本日凌晨（次日自然日）") }
                        if(row.following) {
                            V69Field("凌晨微信",row.nextWechat,editable){changeCollector(index,row.copy(nextWechat=it))}
                            V69Field("凌晨支付宝",row.nextAlipay,editable){changeCollector(index,row.copy(nextAlipay=it))}
                            V69Field("凌晨现金",row.nextCash,editable){changeCollector(index,row.copy(nextCash=it))}
                        }
                        if(collectors.size>1) TextButton(onClick={collectors=collectors.filterIndexed{i,_->i!=index};clearPreview()},enabled=editable){Text("删除收款人")}
                        HorizontalDivider()
                    }
                }
                TextButton(onClick={collectors=collectors+CollectorDraft();clearPreview()},enabled=editable && collectors.size<12){Text("＋ 添加收款人")}
                V69Field("费用",expense,editable){expense=it;clearPreview()}
                V69Pick("费用付款人",listOf(Choice("","未指定"))+people,payer,editable){payer=it;clearPreview()}
                V69Field("开摊库存估值",opening,editable){opening=it;clearPreview()}
                V69Field("收摊库存估值",closing,editable){closing=it;clearPreview()}
            }
            else -> {
                val transfers=ctx.rows("transfers")
                V69Pick("原日结转账",transfers.map { Choice(it.getString("sync_id"),
                    it.getString("from")+" → "+it.getString("to")+" · "+it.getString("settled")+"/"+it.getString("amount")) },transfer,editable) {
                    transfer=it;target=transfers.first { r->r.getString("sync_id")==it }.getString("amount");clearPreview()
                }
                V69Field("实际累计已转账金额（0 为撤销登记）",target,editable){target=it;clearPreview()}
            }
        }
        Button(onClick={task {
            val intent=makeIntent()
            prepared=withContext(Dispatchers.IO){cloud.prepareV69Work(book,date,ctx.getString("context_hash"),intent)}
        }},enabled=editable,modifier=Modifier.fillMaxWidth()){Text("核对本次录入")}
    }
    prepared?.let { p ->
        Text(p.label+" · "+p.date,style=MaterialTheme.typography.titleSmall)
        p.summary.forEach { Text(it,style=MaterialTheme.typography.bodySmall) }
        Button(onClick={confirm=true},enabled=canEdit,modifier=Modifier.fillMaxWidth()){Text("确认保存并提交")}
    }
    if(message.isNotBlank()) Text(message,style=MaterialTheme.typography.bodySmall)
    if(confirm && prepared!=null) {
        val p=prepared!!
        AlertDialog(onDismissRequest={confirm=false},title={Text("确认"+p.label+"？")},
            text={Text(if(p.kind=="transfer") "仅确认实际已经发生的转账；撤销登记不会退回真实款项。原请求保存后提交。" else "按所示金额保存原请求并提交，来源变化时拒绝。")},
            confirmButton={TextButton(onClick={confirm=false;task{
                try { message=withContext(Dispatchers.IO){cloud.submitV69Work(book,p)} }
                finally { context=null;clearPreview();onChanged() }
            }}){Text("确认")}},dismissButton={TextButton(onClick={confirm=false}){Text("取消")}})
    }
    if(retry) AlertDialog(onDismissRequest={retry=false},title={Text("按原请求重试？")},
        text={Text("先查原回执，只有原来源未变化才发送同一请求，不生成新操作。")},
        confirmButton={TextButton(onClick={retry=false;task{
            try { message=withContext(Dispatchers.IO){cloud.recoverV69Work(book,true)} }
            finally { context=null;clearPreview();onChanged() }
        }}){Text("确认重试")}},dismissButton={TextButton(onClick={retry=false}){Text("取消")}})
    HorizontalDivider()
}
@Composable private fun V69Field(label:String,value:String,enabled:Boolean,onChange:(String)->Unit) {
    OutlinedTextField(value,onChange,label={Text(label)},singleLine=true,enabled=enabled,modifier=Modifier.fillMaxWidth())
}
@Composable private fun V69Pick(label:String,values:List<Choice>,selected:String,enabled:Boolean,onChange:(String)->Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick={open=true},enabled=enabled && values.isNotEmpty(),modifier=Modifier.fillMaxWidth()) {
            Text(label+"："+(values.firstOrNull{it.id==selected}?.label ?: "请选择"))
        }
        DropdownMenu(open,{open=false},modifier=Modifier.heightIn(max=320.dp)) {
            values.forEach { c->DropdownMenuItem(text={Text(c.label)},onClick={open=false;onChange(c.id)}) }
        }
    }
}

package com.tianxian.fruit.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.tianxian.fruit.sync.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext

/** Explicit long-range read. Separate from the page's cumulative balance
 * and from the original settlement writer. Cancels on scope/sync changes. */
@Composable
internal fun DirectFundRangeSummarySection(cloud:CloudSyncManager,session:CloudSession,book:LedgerBook,
    scope:DirectBusinessV115.Scope,range:DirectFundDateRange.Range,dataVersion:Int,request:Int,
    selected:String?,allowRead:Boolean) {
    key(scope,range,dataVersion,request) {
        var loading by remember{mutableStateOf(false)}
        var trigger by remember{mutableStateOf(0)}
        var done by remember{mutableStateOf(0)}
        var issue by remember{mutableStateOf(false)}
        var value by remember{mutableStateOf<DirectFundRangeSummaryV115.Summary?>(null)}
        val valid=range.days in 32L..3660L
        LaunchedEffect(trigger,allowRead,loading) {
            if(!allowRead || !loading || !valid)return@LaunchedEffect
            val loaded=mutableListOf<DirectFundRangeSummaryV115.Page>()
            done=0;issue=false;value=null
            try {
                val pages=DirectFundRangeSummaryV115.pages(range)
                for(p in pages) {
                    coroutineContext.ensureActive()
                    val item=try { withContext(Dispatchers.IO) {
                        val args=scope.body()+mapOf("start" to p.start,"end" to p.end)
                        val funds=DirectFundBalanceV115.parse(scope,p.start,p.end,
                            cloud.directBusinessV115Call(session,book,scope,"/finance/fund-evidence",args))
                        val report=try {
                            DirectUnifiedReportV115.parse(scope,p.start,p.end,
                                cloud.directBusinessV115Call(session,book,scope,"/finance/unified-report",args))
                        } catch(e:CancellationException){throw e} catch(_:Exception){null}
                        DirectFundRangeSummaryV115.Page(p,funds,report)
                    }} catch(e:CancellationException){throw e} catch(_:Exception){null}
                    check(cloud.session()?.let(::sharedBusinessSessionKey)==scope.sessionKey &&
                        BusinessDayClock.currentDay()==scope.day)
                    if(item!=null)loaded.add(item)
                    done++
                }
                value=DirectFundRangeSummaryV115.summarize(range,loaded)
            } catch(e:CancellationException){throw e}
            catch(_:Exception){issue=true;value=null}
            finally{loading=false}
        }
        LaunchedEffect(allowRead){if(!allowRead){loading=false;value=null}}
        if(!valid) {
            Text("完整范围汇总最多3660天，请缩短筛选范围。",style=MaterialTheme.typography.labelSmall)
        } else {
            Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                OutlinedButton(enabled=allowRead && !loading,onClick={trigger++;loading=true},modifier=Modifier.weight(1f)){
                    Text("核对完整筛选范围")
                }
                if(loading)TextButton(onClick={loading=false;value=null}){Text("取消")}
            }
            if(loading){
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text("已读取 $done/${DirectFundRangeSummaryV115.pages(range).size} 页",style=MaterialTheme.typography.labelSmall)
            }
            if(issue)Text("完整范围证据不一致，请刷新后重试。",color=MaterialTheme.colorScheme.error)
            value?.let{r->
                Card(Modifier.fillMaxWidth()){
                    Column(Modifier.padding(10.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
                        Text("完整范围核实小计",fontWeight=FontWeight.Bold)
                        Text("${range.start} ～ ${range.end}",style=MaterialTheme.typography.labelSmall)
                        fun amount(v:Long?)=v?.let{DirectBusinessV115FinanceForm.amount(it)} ?: "—"
                        val p=selected?.let{r.people[it]}
                        if(selected==null){
                            DirectSettlementSummaryRow("采购金额",amount(r.purchase))
                            DirectSettlementSummaryRow("营业额",amount(r.revenue))
                            DirectSettlementSummaryRow("利润",amount(r.profit))
                            DirectSettlementSummaryRow("已执行资金结算",amount(r.executed))
                        } else {
                            DirectSettlementSummaryRow("个人采购",amount(p?.purchase))
                            DirectSettlementSummaryRow("个人费用",amount(p?.expense))
                            DirectSettlementSummaryRow("个人收款",amount(p?.revenue))
                            DirectSettlementSummaryRow("个人利润/亏损",amount(p?.profit))
                            DirectSettlementSummaryRow("经营资金差",amount(p?.operatingBalance))
                            DirectSettlementSummaryRow("实际转出",amount(p?.sent))
                            DirectSettlementSummaryRow("实际转入",amount(p?.received))
                            DirectSettlementSummaryRow("已执行转账",amount(p?.executed))
                        }
                        val op=if(selected==null)r.operating else p?.operatingDays ?: 0
                        val flow=if(selected==null)r.transfer else p?.transferDays ?: 0
                        Text("读取 ${r.loaded}/${r.requested} 天 · 经营 $op/${r.requested} 天 · 实转 $flow/${r.requested} 天",
                            style=MaterialTheme.typography.labelSmall,color=if(op<r.requested || flow<r.requested)MaterialTheme.colorScheme.error else Color.Gray)
                        if((p?.defaultRuleDays ?: 0)>0)Text("含按当前默认规则估算的利润分配 ${p?.defaultRuleDays} 天",style=MaterialTheme.typography.labelSmall)
                        Text("分段读取，非同一事务快照；缺失证据不按零。不参与累计余额、结清或当前页分享。",style=MaterialTheme.typography.labelSmall,color=Color.Gray)
                    }
                }
            }
        }
    }
}

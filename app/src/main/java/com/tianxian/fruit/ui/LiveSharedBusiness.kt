package com.tianxian.fruit.ui

import androidx.compose.runtime.*
import com.tianxian.fruit.sync.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/** Read-only operational view. A source's latest saved amount is visible even
 * before the independent accounting projection has been created or updated.
 * Do not write SQLite, create posting receipts, or call a finance endpoint. */
internal data class LiveSharedBusinessRow(
    val sourceBook:String, val sourceLabel:String, val day:String,
    val originalId:String, val originalVersion:Long, val sourceStore:String,
    val targetStore:String?, val revenue:String
)
internal data class LiveSharedBusinessState(
    val rows:List<LiveSharedBusinessRow> = emptyList(),
    val error:Boolean = false
) {
    fun at(store:String):List<LiveSharedBusinessRow> =
        rows.filter { store.isNotBlank() && it.targetStore == store }
    fun outside(stores:Set<String>):List<LiveSharedBusinessRow> =
        rows.filter { it.targetStore == null || it.targetStore !in stores }
}

@Composable
internal fun rememberLiveSharedBusiness(session:CloudSession?,book:LedgerBook,day:String,
    dataVersion:Int):LiveSharedBusinessState {
    val client=remember(session,book.id,book.cloudBookId,book.cloudEnabled,book.permission,book.name) {
        if(session==null || !book.cloudEnabled || book.permission!="OWNER" ||
            book.id!=book.cloudBookId || V69ReadOnlyPolicy.isDedicated(book.name)) null
        else runCatching { UnifiedSharingClient(session,book.id) }.getOrNull()
    }
    var state by remember(client,day) { mutableStateOf(LiveSharedBusinessState()) }
    LaunchedEffect(client,day,dataVersion) {
        if(client==null) return@LaunchedEffect
        while(isActive) {
            state=try {
                withContext(Dispatchers.IO) {
                    if(!client.businessReadSupported()) LiveSharedBusinessState()
                    else {
                        val center=client.center()
                        val grants=center.grants.filter { it.recipient==client.book &&
                            it.source!=client.book && it.module==SharingModule.BUSINESS &&
                            it.state=="ACTIVE" && it.access!=SharingAccess.NONE }
                        val rows=mutableListOf<LiveSharedBusinessRow>()
                        var error=grants.size>12
                        for(g in grants.take(12)) {
                            try {
                                for(row in client.businessDay(g,day).rows) {
                                    rows+=LiveSharedBusinessRow(g.source,center.labels[g.source]
                                        ?: "共享账本 …"+g.source.takeLast(8),day,row.id,row.version,
                                        row.store,row.targetStoreId?.takeIf{row.mapped},row.revenue)
                                }
                            } catch(e:CancellationException){throw e}
                            catch(_:Exception){error=true}
                        }
                        LiveSharedBusinessState(rows.distinctBy{it.sourceBook to it.originalId},error)
                    }
                }
            } catch(e:CancellationException){throw e}
            catch(_:Exception){
                // No stale account/grant data after an unsuccessful refresh.
                LiveSharedBusinessState(error=true)
            }
            delay(30_000L)
        }
    }
    return state
}

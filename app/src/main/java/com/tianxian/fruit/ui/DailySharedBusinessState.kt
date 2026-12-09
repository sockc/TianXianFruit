package com.tianxian.fruit.ui

import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.tianxian.fruit.sync.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/** Procurement-style shared list: a remote record retains source identity.
 * Reference status is independent metadata, never a read or edit prerequisite.
 * No second financial record is created by this state holder. */
internal data class DailySharedBusinessEntry(
    val grant:UnifiedGrant,val row:SharedBusinessRow,val label:String,
    val day:String,val referenceEnabled:Boolean?,val canEdit:Boolean
)
internal data class DailySharedBusinessState(
    val rows:List<DailySharedBusinessEntry> = emptyList(),
    val outgoing:List<UnifiedGrant> = emptyList(),
    val supported:Boolean = false,val error:Boolean = false,
    val client:UnifiedSharingClient? = null,val canEdit:Boolean=false
)

@Composable
internal fun rememberDailySharedBusinessState(session:CloudSession?,book:LedgerBook,day:String,
    dataVersion:Int,refresh:Int):DailySharedBusinessState {
    val context=LocalContext.current.applicationContext
    val runtime=remember(context){SharedImportRecoveryRuntime.get(context)}
    val client=remember(session,book.id,book.cloudBookId,book.cloudEnabled,book.permission,book.name){
        if(session==null || !book.cloudEnabled || book.permission!="OWNER" ||
            book.id!=book.cloudBookId || V69ReadOnlyPolicy.isDedicated(book.name))null
        else runCatching{UnifiedSharingClient(session,book.id)}.getOrNull()
    }
    var state by remember(client,day){mutableStateOf(DailySharedBusinessState())}
    fun active():Boolean{
        val selected=runtime.ledgerManager.currentBook()
        return client!=null && client.sameSession(runtime.cloud.session()) &&
            selected.id==book.id && selected.cloudBookId==book.id &&
            selected.cloudEnabled && selected.permission=="OWNER"
    }
    LaunchedEffect(client,day,dataVersion,refresh){
        if(client==null)return@LaunchedEffect
        while(isActive && active()){
            val next=try{
                withContext(Dispatchers.IO){
                    check(active())
                    val capability=client.directBusinessCapabilities()
                    if(!capability.first)DailySharedBusinessState()
                    else{
                        val center=client.center()
                        val grants=center.grants.filter{it.recipient==client.book &&
                            it.module==SharingModule.BUSINESS && it.state=="ACTIVE" &&
                            it.access!=SharingAccess.NONE}
                        val entries=mutableListOf<DailySharedBusinessEntry>()
                        var partial=grants.size>12
                        for(g in grants.take(12)){
                            check(active())
                            try{
                                val source=client.businessDay(g,day)
                                val pref=try{client.postingPreference(g).let{it.enabled && day>=it.effectiveDay}}
                                    catch(e:CancellationException){throw e}
                                    catch(_:Exception){null}
                                if(source.blocked>0)partial=true
                                for(row in source.rows){
                                    if(!row.referenceKnown){partial=true;continue}
                                    if(!row.directOriginal)continue // Never re-export an accounting aggregate.
                                    entries+=DailySharedBusinessEntry(g,row,
                                        center.labels[g.source] ?: "共享账号 …"+g.source.takeLast(8),day,pref,
                                        capability.second && g.access==SharingAccess.EDIT)
                                }
                            }catch(e:CancellationException){throw e}
                            catch(_:Exception){partial=true}
                        }
                        val outgoing=center.grants.filter{it.source==client.book &&
                            it.module==SharingModule.BUSINESS && it.state=="ACTIVE" &&
                            it.access!=SharingAccess.NONE}
                        DailySharedBusinessState(entries.distinctBy{it.grant.source to it.row.id},
                            outgoing,true,partial,client,capability.second)
                    }
                }
            }catch(e:CancellationException){throw e}
            catch(_:Exception){DailySharedBusinessState(error=true)}
            // Clear data on session/book mismatch or authorization failure; no
            // cross-account retention and no repeated mutation.
            if(!active()){state=DailySharedBusinessState();break}
            state=next
            delay(20_000L)
        }
    }
    return state
}

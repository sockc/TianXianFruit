package com.tianxian.fruit.ui

import com.tianxian.fruit.sync.DirectBusinessV115
import com.tianxian.fruit.sync.DirectFundBalanceV115
import com.tianxian.fruit.sync.DirectSettlementRecordsV115
import java.math.BigInteger

/** Screen-owned, bounded, memory-only display data. No payment proof, raw
 * response, authority or persistent storage. Exact scope includes session,
 * book, device and operating day; exact dates prevent cross-range reuse. */
internal class DirectSettlementDisplayCache(private val now:()->Long={android.os.SystemClock.elapsedRealtime()}) {
    private data class Key(val scope:DirectBusinessV115.Scope,val start:String,val end:String)
    data class Fund(val through:String,val balances:Map<String,Long>,val names:Map<String,String>)
    data class History(val total:BigInteger)
    private data class Cached<T>(val value:T,val at:Long)
    private val funds=linkedMapOf<Key,Cached<Fund>>()
    private val histories=linkedMapOf<Key,Cached<History>>()
    private var active:DirectBusinessV115.Scope?=null
    private fun key(scope:DirectBusinessV115.Scope,start:String,end:String):Key {
        if(active!=scope){funds.clear();histories.clear();active=scope}
        return Key(scope,start,end)
    }
    private fun <T> put(map:MutableMap<Key,Cached<T>>,key:Key,value:T) {
        map.remove(key);map[key]=Cached(value,now())
        while(map.size>4)map.remove(map.keys.first())
    }
    private fun <T> get(map:MutableMap<Key,Cached<T>>,key:Key):T? {
        val v=map[key] ?: return null
        if(now()-v.at !in 0L..300000L){map.remove(key);return null}
        return v.value
    }
    fun saveFund(scope:DirectBusinessV115.Scope,start:String,end:String,result:DirectFundBalanceV115.Result,names:Map<String,String>) {
        val k=key(scope,start,end)
        val values=result.balances
        if(values==null || result.through!=end || result.days.firstOrNull()?.date!=start){funds.remove(k);return}
        val verifiedNames=DirectFundBalanceV115.displayDays(result).flatMap{it.people.orEmpty()}.associate{it.id to it.name}
        put(funds,k,Fund(end,values.toMap(),(names+verifiedNames).filterKeys{it in values}))
    }
    fun fund(scope:DirectBusinessV115.Scope,start:String,end:String)=get(funds,key(scope,start,end))
    fun saveHistory(scope:DirectBusinessV115.Scope,start:String,end:String,view:DirectSettlementRecordsV115.View) {
        val k=key(scope,start,end)
        val total=view.actualTotal
        if(view.savedDays==null || !view.cutoffRead || total==null){histories.remove(k);return}
        put(histories,k,History(total))
    }
    fun history(scope:DirectBusinessV115.Scope,start:String,end:String)=get(histories,key(scope,start,end))
}

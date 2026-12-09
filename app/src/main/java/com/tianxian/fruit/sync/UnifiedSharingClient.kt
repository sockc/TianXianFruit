package com.tianxian.fruit.sync

import org.json.JSONObject
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

internal data class UnifiedMember(val lo:String,val hi:String,val inviter:String,val state:String,val revision:Long) {
    fun other(book:String):String = when(book) { lo -> hi; hi -> lo; else -> error("成员不属于当前账本") }
}
internal data class UnifiedGrant(val source:String,val recipient:String,val module:SharingModule,
    val state:String,val access:SharingAccess,val cost:Boolean,val revision:Long) {
    fun other(book:String):String = when(book) { source -> recipient; recipient -> source; else -> error("授权不属于当前账本") }
}
internal data class UnifiedCenter(val members:List<UnifiedMember>,val grants:List<UnifiedGrant>)
internal class UnifiedSharingClient(private val session:CloudSession, bookId:String) {
    val book = canonical(bookId)
    companion object {
        fun canonical(value:String):String = UUID.fromString(value).toString().also {
            require(it.equals(value,ignoreCase=true)) { "账本身份无效" }
        }
    }
    private fun request(method:String,path:String,body:JSONObject?=null):JSONObject {
        require(path.startsWith("/api/v1/unified-sharing/"))
        val base=session.baseUrl.trim().trimEnd('/')
        require(base.startsWith("https://") || base.startsWith("http://"))
        val conn=URL(base+path).openConnection() as HttpURLConnection
        try {
            conn.instanceFollowRedirects=false
            conn.requestMethod=method
            conn.connectTimeout=8000
            conn.readTimeout=12000
            conn.setRequestProperty("Authorization","Bearer ${session.token}")
            conn.setRequestProperty("Accept","application/json")
            if(body!=null) {
                conn.doOutput=true
                conn.setRequestProperty("Content-Type","application/json; charset=utf-8")
                conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }
            val status=conn.responseCode
            if(status !in 200..299) throw CloudApiException(status,when(status) {
                401 -> "登录已过期，请重新登录"
                403,404 -> "当前账本未获得共享管理权限"
                409 -> "共享配置已变化，请刷新后重试"
                else -> "共享服务 HTTP $status"
            })
            val raw=conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            return JSONObject(raw)
        } finally { conn.disconnect() }
    }
    private val prefix="/api/v1/unified-sharing"
    fun supported():Boolean = try {
        val c=request("GET","$prefix/capabilities")
        c.optInt("version")==2 && c.optBoolean("grant_management") && c.optBoolean("member_management")
    } catch(e:CloudApiException) { if(e.statusCode==404 || e.statusCode==503) false else throw e }
    private fun <T> rows(array:JSONArray,parse:(JSONObject)->T):List<T> =
        (0 until array.length()).map { parse(array.getJSONObject(it)) }
    fun center():UnifiedCenter {
        val c=request("GET","$prefix/center?book=$book")
        val members=rows(c.getJSONArray("members")) { j ->
            UnifiedMember(canonical(j.getString("book_lo")),canonical(j.getString("book_hi")),
                canonical(j.getString("inviter_book_id")),j.getString("state"),j.getLong("revision")).also {
                require(it.lo<it.hi && it.other(book)!=book && it.inviter in setOf(it.lo,it.hi) &&
                    it.revision>0 && it.state in setOf("INVITED","ACTIVE","DECLINED","CLOSED"))
            }
        }
        val grants=rows(c.getJSONArray("grants")) { j ->
            UnifiedGrant(canonical(j.getString("source_book_id")),canonical(j.getString("recipient_book_id")),
                SharingModule.valueOf(j.getString("module")),j.getString("state"),
                SharingAccess.valueOf(j.getString("access_level")),j.getBoolean("cost_visible"),j.getLong("revision")).also {
                require(it.other(book)!=book && it.revision>0 && it.access!=SharingAccess.NONE &&
                    it.state in setOf("REQUESTED","OFFERED","ACTIVE","REJECTED","REVOKED") &&
                    (!it.cost || it.module==SharingModule.INVENTORY) &&
                    (it.state!="REQUESTED" || it.source==book))
            }
        }
        require(members.distinctBy { it.other(book) }.size==members.size)
        require(grants.distinctBy { Triple(it.source,it.recipient,it.module) }.size==grants.size)
        return UnifiedCenter(members,grants)
    }
    private fun scope(source:String,recipient:String,module:SharingModule,revision:Long):JSONObject {
        require(source!=recipient && (source==book || recipient==book) && revision>=0)
        return JSONObject().put("source",canonical(source)).put("recipient",canonical(recipient))
            .put("module",module.name).put("expected_revision",revision)
    }
    fun invite(other:String,revision:Long) {
        require(canonical(other)!=book && revision>=0)
        request("POST","$prefix/members/invite",JSONObject().put("inviter",book)
            .put("recipient",canonical(other)).put("expected_revision",revision))
    }
    fun memberDecision(other:String,action:String,revision:Long) {
        require(canonical(other)!=book && revision>=0 && action in setOf("ACCEPT","DECLINE","CLOSE"))
        request("POST","$prefix/members/decision",JSONObject().put("book",book)
            .put("other",canonical(other)).put("action",action).put("expected_revision",revision))
    }
    fun offer(other:String,module:SharingModule,access:SharingAccess,cost:Boolean,revision:Long) {
        require(access!=SharingAccess.NONE && (!cost || module==SharingModule.INVENTORY))
        request("POST","$prefix/offer",scope(book,canonical(other),module,revision)
            .put("access",access.name).put("cost_visible",cost))
    }
    fun decide(grant:UnifiedGrant,action:String) {
        require(if(grant.source==book) action in setOf("DENY","REVOKE")
            else grant.recipient==book && action in setOf("ACCEPT","DECLINE","LEAVE"))
        request("POST","$prefix/decision",scope(grant.source,grant.recipient,grant.module,grant.revision)
            .put("action",action))
    }
}

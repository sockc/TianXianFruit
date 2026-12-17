package com.tianxian.fruit.sync

import org.json.JSONObject
import java.util.UUID
import java.time.Instant

/** Server owns the two direction revisions and transaction; no client-side reciprocal POST. */
internal class SharedBusinessBilateralClient(private val cloud:CloudSyncManager,
    private val session:CloudSession, bookId:String) {
    private val book=uuid(bookId)
    data class Direction(val state:String?,val revision:Long,val editAllowed:Boolean,
        val editRevision:Long,val expired:Boolean)
    data class Offer(val senderAllowEdit:Boolean,val expired:Boolean)
    data class Options(val source:String,val recipient:String,val forward:Direction,val reverse:Direction,
        val offer:Offer?,val editEnabled:Boolean,val reverseOutcome:String?=null)
    companion object {
        /** Cached new-term grants expire locally too. Legacy grants lack an expiry. */
        fun effectiveGrantState(state:String,expiresAt:String?,now:Instant=Instant.now()):String {
            val expiry=expiresAt?.let { Instant.parse(it) }
            return if(state=="ACTIVE" && expiry!=null && !now.isBefore(expiry)) "EXPIRED" else state
        }
        private fun uuid(value:String)=UUID.fromString(value).toString()
        private fun bool(raw:JSONObject,name:String):Boolean =
            raw.get(name).let { require(it is Boolean); it as Boolean }
        private fun direction(raw:JSONObject):Direction {
            require(raw.has("state"))
            val state=if(raw.isNull("state")) null else raw.getString("state")
            fun revision(key:String):Long = raw.get(key).let {
                require(it is Int || it is Long); (it as Number).toLong()
            }
            val rev=revision("revision")
            val editRev=revision("edit_revision")
            val edit=bool(raw,"edit_allowed")
            val expired=bool(raw,"expired")
            require(state in listOf(null,"INVITED","ACTIVE","REVOKED","DECLINED"))
            require(if(state==null) rev==0L else rev>0L)
            require(editRev>=0 && (!edit || (state=="ACTIVE" && editRev>0)))
            require(!expired || state=="ACTIVE")
            return Direction(state,rev,edit,editRev,expired)
        }
        fun decode(raw:JSONObject,source:String,recipient:String):Options {
            require(raw.get("contract")==1 && raw.get("duration_days")==365)
            val s=uuid(source);val r=uuid(recipient)
            require(s!=r && raw.getString("source")==s && raw.getString("recipient")==r)
            val forward=direction(raw.getJSONObject("forward"))
            val reverse=direction(raw.getJSONObject("reverse"))
            require(raw.has("offer"))
            val offer=if(raw.isNull("offer")) null else raw.getJSONObject("offer").let {
                require(forward.state=="INVITED")
                Offer(bool(it,"sender_allow_edit"),bool(it,"expired"))
            }
            val outcome=if(raw.has("reverse_outcome")) raw.getString("reverse_outcome").also {
                require(it in setOf("CREATED","EXISTING","UNCHANGED"))
            } else null
            return Options(s,r,forward,reverse,offer,bool(raw,"edit_enabled"),outcome)
        }
    }
    fun options(source:String,recipient:String):Options {
        val s=uuid(source);val r=uuid(recipient)
        require(s!=r && (s==book || r==book))
        return decode(cloud.sharedBusinessBilateralRequest(session,"GET",
            "/bilateral-options?source=$s&recipient=$r"),s,r)
    }
    private fun body(o:Options)=JSONObject().put("source",o.source).put("recipient",o.recipient)
        .put("expected_revision",o.forward.revision).put("expected_reverse_revision",o.reverse.revision)
    fun invite(o:Options,allowEdit:Boolean):Options {
        require(o.source==book && o.forward.state in listOf(null,"REVOKED","DECLINED"))
        require(!allowEdit || o.editEnabled)
        val saved=decode(cloud.sharedBusinessBilateralRequest(session,"POST","/bilateral-invite",
            body(o).put("allow_edit",allowEdit)),o.source,o.recipient)
        require(saved.forward.state=="INVITED" && saved.forward.revision==o.forward.revision+1 &&
            saved.reverse==o.reverse && saved.offer==Offer(allowEdit,false))
        return saved
    }
    fun accept(o:Options,shareBack:Boolean,allowEdit:Boolean):Options {
        require(o.recipient==book && o.forward.state=="INVITED" && o.offer?.expired==false)
        require(!allowEdit || (shareBack && o.reverse.state!="ACTIVE" && o.editEnabled))
        require(!shareBack || !o.reverse.expired)
        val saved=decode(cloud.sharedBusinessBilateralRequest(session,"POST","/bilateral-accept",
            body(o).put("share_back",shareBack).put("allow_edit",allowEdit)),o.source,o.recipient)
        require(saved.forward.state=="ACTIVE" && saved.forward.revision==o.forward.revision+1 &&
            saved.forward.editAllowed==o.offer!!.senderAllowEdit && saved.offer==null)
        if(shareBack && o.reverse.state!="ACTIVE") {
            require(saved.reverseOutcome=="CREATED" && saved.reverse.state=="ACTIVE" &&
                saved.reverse.revision==o.reverse.revision+1 && saved.reverse.editAllowed==allowEdit)
        } else {
            require(saved.reverse==o.reverse && saved.reverseOutcome==
                (if(o.reverse.state=="ACTIVE" && !o.reverse.expired) "EXISTING" else "UNCHANGED"))
        }
        return saved
    }
}

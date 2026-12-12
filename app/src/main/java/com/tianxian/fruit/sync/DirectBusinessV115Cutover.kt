package com.tianxian.fruit.sync

/** One-time switch. No per-record admission, no client-generated financial data.
 * The server token binds the exact migration plan. On uncertain outcome, read
 * preferences again; do not automatically submit another plan. */
internal object DirectBusinessV115Cutover {
    data class Proof(val scope:DirectBusinessV115.Scope,val preferences:DirectBusinessV115.Preferences,
        val token:String,val affected:Int)
    private fun eligible(state:DirectBusinessV115Screen.State,scope:DirectBusinessV115.Scope):DirectBusinessV115.Preferences {
        check(state.fresh && state.day==scope.day && state.mode==DirectBusinessV115.Mode.LEGACY)
        val prefs=requireNotNull(state.preferences)
        require(prefs.mode==DirectBusinessV115.Mode.LEGACY && prefs.entries.none { it.enabled && !it.usable })
        return prefs
    }
    fun preview(state:DirectBusinessV115Screen.State,scope:DirectBusinessV115.Scope,post:DirectBusinessV115Operations.Transport):Proof {
        val prefs=eligible(state,scope)
        val r=post.post(scope,"/cutover/preview",scope.body())
        require(r["book_id"]==scope.book && r["day"]==scope.day)
        val token=r["expected"] as String;require(token.matches(Regex("[0-9a-f]{64}")))
        val selected=(r["selected"] as List<*>).map { it as String }
        require(selected.distinct().size==selected.size && selected.toSet()==prefs.entries.filter{it.usable}.map{it.source}.toSet())
        val items=(r["items"] as List<*>).map { it as Map<*,*> }
        val ids=items.map { (it["record"] as String).also { id->require(id.isNotBlank() && id.length<=80) } }
        require(ids.distinct().size==ids.size && items.all { it["action"] in setOf("RESTORE_OWN","RETIRE_PURE_COPY","KEEP_TOMBSTONE") })
        return Proof(scope,prefs,token,items.size)
    }
    fun commit(state:DirectBusinessV115Screen.State,scope:DirectBusinessV115.Scope,proof:Proof,
        post:DirectBusinessV115Operations.Transport):DirectBusinessV115Screen.State {
        require(proof.scope==scope && proof.preferences==eligible(state,scope))
        val fresh=DirectBusinessV115.preferences(scope,post.post(scope,"/preferences",scope.body()))
        // A previous request may have committed despite loss of its response.
        // Read back current mode, without a second write.
        if(fresh.mode==DirectBusinessV115.Mode.DIRECT) return DirectBusinessV115Screen.read(state,scope,post)
        require(fresh==proof.preferences) { "DIRECT_CUTOVER_PREFERENCE_CHANGED" }
        val r=post.post(scope,"/cutover/commit",scope.body()+("expected" to proof.token))
        require(r["book_id"]==scope.book && r["day"]==scope.day)
        val actual=DirectBusinessV115Screen.read(state,scope,post)
        check(actual.mode==DirectBusinessV115.Mode.DIRECT && actual.fresh) { "DIRECT_CUTOVER_UNCONFIRMED" }
        return actual
    }
}

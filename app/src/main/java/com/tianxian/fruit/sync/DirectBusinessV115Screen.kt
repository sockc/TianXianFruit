package com.tianxian.fruit.sync

/** Authoritative screen state. Never infer a total from the display-only shared cache. */
internal object DirectBusinessV115Screen {
    data class State(
        val mode: DirectBusinessV115.Mode = DirectBusinessV115.Mode.UNKNOWN,
        val preferences: DirectBusinessV115.Preferences? = null,
        val totals: DirectBusinessV115.Totals? = null,
        val day: String? = null,
        val fresh: Boolean = false,
        val totalsUnavailable: Boolean = false
    ) {
        fun unavailable() = copy(preferences = null, totals = null, fresh = false, totalsUnavailable = true)
        fun maySetPreference(currentDay:String) = fresh && day == currentDay && preferences != null
        fun visibleTotals(selectedDay:String) = totals.takeIf { fresh && day == selectedDay && mode == DirectBusinessV115.Mode.DIRECT }
    }
    fun read(previous:State, scope:DirectBusinessV115.Scope, post:DirectBusinessV115Operations.Transport):State {
        val prefs=DirectBusinessV115.preferences(scope,post.post(scope,"/preferences",scope.body()))
        val mode=DirectBusinessV115.resolveMode(previous.mode,prefs.mode)
        // A server reporting legacy after direct cutover cannot enable old paths.
        if(mode!=prefs.mode) return previous.unavailable()
        val totals=if(mode==DirectBusinessV115.Mode.DIRECT) try {
            val raw=post.post(scope,"/effective",scope.body())
            val day=raw["day"] as Map<*,*>
            val subscriptions=(day["subscriptions"] as List<*>).map { it as Map<*,*> }
            val expected=prefs.entries.filter { it.usable }.associate { it.source to it.grant }
            val actual=subscriptions.associate { (it["source"] as String) to when(val revision=it["grant_revision"]) {
                is Int -> revision.toLong(); is Long -> revision; else -> error("GRANT_REVISION_REQUIRED")
            } }
            require(actual.size==subscriptions.size && actual==expected) { "DIRECT_PREFERENCE_CHANGED" }
            DirectBusinessV115.effective(scope,raw)
        } catch(e:java.util.concurrent.CancellationException) { throw e }
        catch(_:Exception) { null } else null
        // Preference readback remains available for repairing a revoked grant;
        // missing finance totals never become zero or a local-cache estimate.
        return State(mode,prefs,totals,scope.day,true,mode==DirectBusinessV115.Mode.DIRECT && totals==null)
    }
    data class Setting(val checked:Boolean,val revision:Long,val requiresReauthorization:Boolean)
    fun setting(state:State,source:String):Setting {
        val entry=state.preferences?.entries?.singleOrNull { it.source==source }
        return Setting(entry?.usable==true,entry?.revision?:0L,entry?.enabled==true && !entry.usable)
    }
    fun update(state:State,scope:DirectBusinessV115.Scope,source:String,enabled:Boolean,post:DirectBusinessV115Operations.Transport):State {
        check(state.maySetPreference(scope.day)) { "DIRECT_PREFERENCE_REFRESH_REQUIRED" }
        val request=DirectBusinessV115.preferenceRequest(scope,source,enabled,setting(state,source).revision)
        post.post(scope,"/preferences/set",request)
        // Read server truth, not the requested switch value. No optimistic accounting.
        val result=read(state,scope,post)
        check(result.fresh && setting(result,source).checked==enabled) { "DIRECT_PREFERENCE_UNCONFIRMED" }
        return result
    }
}

package com.tianxian.fruit.sync

/** Cache visibility is not mutation authorization. No elapsed-time/TTL input. */
internal object SharedBusinessCachePolicyV129 {
    data class Scope(val active:Boolean,val revision:Long,val periods:List<SharedBusinessVisibilityPolicy.Period>)
    fun visible(sameIdentity:Boolean,day:String,snapshotRevision:Long,serverDay:String?,
        verifiedScope:Scope?,manifestExists:Boolean):Boolean {
        if(!sameIdentity || snapshotRevision<=0)return false
        // Existing V107 files are account-scoped and server-validated at ingest.
        // Once an authoritative manifest exists, a missing grant is a denial.
        if(!manifestExists)return true
        if(serverDay==null || verifiedScope==null || !verifiedScope.active)return false
        return SharedBusinessResetPolicy.canDisplay(snapshotRevision,verifiedScope.revision) &&
            SharedBusinessVisibilityPolicy.mayPull(day,serverDay,true,verifiedScope.periods)
    }
    enum class ReadFailure { CLEAR_ACCOUNT, REMOVE_SOURCE, REMOVE_DAY, KEEP_READ_ONLY }
    fun readFailure(status:Int?,grantEndpoint:Boolean=false):ReadFailure = when {
        status==401 -> ReadFailure.CLEAR_ACCOUNT
        grantEndpoint && status in setOf(403,404) -> ReadFailure.CLEAR_ACCOUNT
        status==403 -> ReadFailure.REMOVE_SOURCE
        status in setOf(404,409,422) && !grantEndpoint -> ReadFailure.REMOVE_DAY
        else -> ReadFailure.KEEP_READ_ONLY
    }
}

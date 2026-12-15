package com.tianxian.fruit.sync

/** Independently verified as-of-date reads. Never derive a cumulative value
 * from daily residual, never expose write authority, and never join unrelated
 * snapshots into an exact outstanding window. */
internal object DirectFundAsOfV115 {
    data class Point(val date:String,val balances:Map<String,Long>?,val reason:String?)
    fun point(reference:DirectFundBalanceV115.Result,read:DirectFundBalanceV115.Result,date:String):Point {
        require(date<=reference.through && read.through==date)
        val expected=reference.days.singleOrNull{it.date==date} ?: error("FUND_AS_OF_DATE")
        val actual=read.days.singleOrNull() ?: error("FUND_AS_OF_SINGLE_DAY")
        require(actual.date==date && actual==expected && read.effectiveDay==reference.effectiveDay)
        if(read.balances==null)return Point(date,null,read.reason)
        require(read.center!=null && read.center in read.balances)
        if(reference.balances!=null) {
            require(reference.openingBasis!=null && read.openingBasis==reference.openingBasis &&
                read.center==reference.center && read.balances.keys==reference.balances.keys)
            if(date==reference.through)require(read.balances==reference.balances)
        }
        return Point(date,read.balances.toMap(),null)
    }
    fun endpoint(reference:DirectFundBalanceV115.Result)=Point(reference.through,reference.balances,reference.reason)
    fun sameSnapshot(reference:DirectFundBalanceV115.Result,date:String):Point? =
        (reference.displayHistory?.days?.get(date) ?: reference.legacyDisplay?.days?.get(date)?.balances)?.let{Point(date,it,null)}
    /** Only the latest explicitly observed zero in the loaded dates. It is
     * NOT the latest checkpoint in the entire ledger. */
    fun observedZero(points:Collection<Point>,id:String):String? =
        points.filter{it.balances?.get(id)==0L}.maxOfOrNull{it.date}
}

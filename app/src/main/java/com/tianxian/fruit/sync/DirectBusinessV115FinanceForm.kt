package com.tianxian.fruit.sync

import java.math.BigDecimal

/** Exact UI input conversion, never guesses native partner identities. */
internal object DirectBusinessV115FinanceForm {
    fun amount(fen:Long):String=BigDecimal.valueOf(fen,2).toPlainString()
    fun percent(milli:Long):String=BigDecimal.valueOf(milli,3).stripTrailingZeros().toPlainString()
    fun parsePercent(raw:String):Long {
        require(raw.matches(Regex("[0-9]{1,3}(\\.[0-9]{1,3})?")))
        return BigDecimal(raw).movePointRight(3).longValueExact().also{require(it in 0..100000)}
    }
    fun parsePayment(raw:String,maximum:Long):Long {
        require(raw.matches(Regex("[0-9]{1,16}(\\.[0-9]{1,2})?")))
        return BigDecimal(raw).movePointRight(2).longValueExact().also{require(it in 0..maximum)}
    }
    fun ratios(partners:List<DirectBusinessV115Finance.Partner>,inputs:Map<String,String>):List<DirectBusinessV115.Ratio> {
        val ids=partners.map{it.id}
        require(ids.isNotEmpty() && ids.distinct().size==ids.size && inputs.keys==ids.toSet())
        val result=ids.map{DirectBusinessV115.Ratio(it,parsePercent(inputs.getValue(it)))}
        require(result.sumOf{it.milliPercent}==100000L)
        return result
    }
    fun defaults(partners:List<DirectBusinessV115Finance.Partner>,saved:List<DirectBusinessV115.Ratio>):Map<String,String> {
        require(partners.map{it.id}.distinct().size==partners.size)
        val m=saved.associate{it.partner to it.milliPercent}
        require(m.size==saved.size && partners.map{it.id}.containsAll(m.keys))
        // No automatic allocation if no saved rule. User explicitly inputs percentages.
        return partners.associate{it.id to (m[it.id]?.let(::percent) ?: if(saved.isEmpty()) "" else "0")}
    }
}

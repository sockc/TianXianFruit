package com.tianxian.fruit.data

import org.json.JSONObject

/** Parse only the explicitly versioned server status; malformed status must stop sync. */
internal object V64FinanceCorrectionJson {
    fun parse(raw: JSONObject, bookId: String): V64FinanceCorrection {
        require(raw.getInt("version") == 1 && raw.getString("book_id") == bookId)
        val dates = raw.getJSONArray("protected_dates")
        val dateList = (0 until dates.length()).map { dates.getString(it) }
        require(dateList.size == dateList.distinct().size)
        fun identities(field: String): List<V64FinanceIdentity> {
            val rows = raw.getJSONArray(field)
            require(rows.length() <= 10000)
            return (0 until rows.length()).map { i ->
                val row = rows.getJSONObject(i)
                V64FinanceIdentity(row.getString("table_name"), row.getString("sync_id"),
                    row.getLong("row_version"), row.getString("date"))
            }
        }
        return V64FinanceCorrection(dateList.toSet(), identities("invalidated"),
            identities("active_finance"), raw.getBoolean("rebuild_enabled")).also { require(it.valid) }
    }
}

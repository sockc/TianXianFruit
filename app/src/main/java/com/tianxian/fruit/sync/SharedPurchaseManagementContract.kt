package com.tianxian.fruit.sync

import org.json.JSONObject
import java.util.UUID

/** Decode authenticated RC20 metadata; never manufacture permission for older servers. */
internal object SharedPurchaseManagementContract {
    data class AssignedBuyer(val syncId: String, val id: Long, val name: String)
    data class Controls(val grantRevision: Long, val own: AssignedBuyer?,
        val source: AssignedBuyer?, val preference: SimpleSharedPurchaseClient.ImportPreference)

    private fun integer(value: Any): Long {
        require(value is Int || value is Long)
        return (value as Number).toLong().also { require(it >= 0) }
    }
    private fun bool(raw: JSONObject, key: String): Boolean =
        raw.get(key).let { require(it is Boolean); it as Boolean }

    fun preference(raw: JSONObject, book: String): SimpleSharedPurchaseClient.ImportPreference {
        require(UUID.fromString(raw.getString("book_id")).toString() == UUID.fromString(book).toString())
        val saved = bool(raw,"enabled")
        val revision = integer(raw.get("revision"))
        val available = if(raw.has("automatic_import_available")) bool(raw,"automatic_import_available") else false
        if (!raw.has("management_contract")) {
            require(!raw.has("purchase_enabled") && !raw.has("effective_enabled"))
            return SimpleSharedPurchaseClient.ImportPreference(saved,revision,available)
        }
        require(integer(raw.get("management_contract")) == 2L)
        val purchase = bool(raw,"purchase_enabled")
        val effective = bool(raw,"effective_enabled")
        require(effective == (saved && available && purchase))
        return SimpleSharedPurchaseClient.ImportPreference(saved,revision,available,purchase,effective)
    }
    private fun buyer(raw: JSONObject,key: String): AssignedBuyer? {
        require(raw.has(key))
        if(raw.isNull(key)) return null
        val row = raw.getJSONObject(key)
        val sid = row.getString("sync_id")
        val name = row.getString("name")
        val id = integer(row.get("id"))
        require(sid.isNotBlank() && sid.length <= 80 && name.isNotBlank() && name.length <= 160 && id > 0)
        return AssignedBuyer(sid,id,name)
    }
    fun controls(raw: JSONObject,book: String): Controls {
        require(integer(raw.get("contract")) == 2L)
        val revision = integer(raw.get("grant_revision")).also { require(it > 0) }
        val pref = preference(raw.getJSONObject("import_preference"),book)
        require(pref.purchaseEnabled != null)
        return Controls(revision,buyer(raw,"own_assigned_buyer"),buyer(raw,"source_assigned_buyer"),pref)
    }
}

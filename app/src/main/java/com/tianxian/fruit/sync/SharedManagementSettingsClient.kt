package com.tianxian.fruit.sync

import org.json.JSONObject
import java.util.UUID

/** RC13 capability is advertised only after server-wide native enforcement. */
internal class SharedManagementSettingsClient(private val cloud: CloudSyncManager,
    private val session: CloudSession, bookId: String) {
    private val book = UUID.fromString(bookId).toString()
    data class Settings(val purchaseEnabled: Boolean, val inventoryView: Boolean,
        val businessEnabled: Boolean, val revision: Long)
    enum class Flag(val wire: String) {
        PURCHASE("purchase_enabled"), INVENTORY("inventory_view"), BUSINESS("business_enabled")
    }
    private fun parse(raw: JSONObject): Settings {
        require(raw.getInt("contract") == 1 && raw.get("inventory_coupled") == true)
        require(UUID.fromString(raw.getString("book_id")).toString() == book)
        fun bool(field: String) = raw.get(field).let { require(it is Boolean); it as Boolean }
        return Settings(bool("purchase_enabled"), bool("inventory_view"), bool("business_enabled"),
            raw.getLong("revision").also { require(it >= 0) })
    }
    fun read(): Settings = parse(cloud.sharedManagementRequest(session, "GET", book))
    fun write(previous: Settings, flag: Flag, value: Boolean): Settings {
        val body = JSONObject().put("book_id", book).put("expected_revision", previous.revision)
            .put(flag.wire, value)
        val saved = parse(cloud.sharedManagementRequest(session, "POST", book, body))
        val expected = when(flag) {
            Flag.PURCHASE -> previous.copy(purchaseEnabled = value)
            Flag.INVENTORY -> previous.copy(inventoryView = value)
            Flag.BUSINESS -> previous.copy(businessEnabled = value)
        }
        require(saved.revision == previous.revision + 1 && saved.copy(revision = previous.revision) == expected)
        return saved
    }
}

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
    enum class ImportMode { PERSONAL, SHARED, BLOCKED }
    data class ImportDecision(val mode: ImportMode, val reference: SharedInventoryImport.Reference? = null,
        val reason: String? = null)
    fun inventoryImport(day: String): ImportDecision {
        val raw = cloud.sharedManagementInventoryImportRequest(session, book, day)
        require(raw.get("contract") == 1 && raw.get("book_id") == book && raw.get("day") == day)
        return when (raw.getString("mode")) {
            "PERSONAL" -> {
                require(!raw.has("reference") && !raw.has("reason"))
                ImportDecision(ImportMode.PERSONAL)
            }
            "SHARED" -> {
                require(!raw.has("reason"))
                ImportDecision(ImportMode.SHARED,
                    SharedInventoryImport.decode(raw.getJSONObject("reference"), book, day))
            }
            "BLOCKED" -> {
                require(!raw.has("reference"))
                ImportDecision(ImportMode.BLOCKED, reason = raw.getString("reason"))
            }
            else -> error("未知共享库存导入模式")
        }
    }
    /** Legacy fallback is permitted only after fresh native relationship reads,
     * for both the selected date and now. Never use the UI's cached grant list. */
    fun legacyPersonalAllowed(day: String, today: String): Boolean {
        val api = SimpleSharedPurchaseClient(session)
        val invites = ScopedPurchaseInvitationClient(session)
        val caps = api.capabilities()
        if (!caps.daily || !invites.isOwnerInviteSupported(book)) return false
        val incoming = invites.listInvitations()
        if (incoming.size >= 50) return false
        return setOf(day,today).all { selected ->
            incoming.none { it.status == "ACCEPTED" && it.covers(selected) } &&
                api.sent(book,selected,caps.period).none { it.status == "ACCEPTED" } &&
                JSONObject(api.dayRaw(selected,book,caps.period)).let { data ->
                    require(data.getString("purchase_date") == selected)
                    val sources = data.getJSONArray("sources")
                    (0 until sources.length()).all { sources.getJSONObject(it).getString("book_id") == book }
                }
        }
    }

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

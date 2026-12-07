package com.tianxian.fruit.sync

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

/**
 * Read-only host-ledger task projection and invitation response transport.
 *
 * Not a ledger sync, membership or official purchase API. It uses the current
 * account's cloud token and never downloads host-book SyncRecords to the local
 * database. Server authorization is mandatory for every request.
 *
 * IMPORTANT: claim and complete endpoints are intentionally NOT exposed here
 * until the independent PostgreSQL concurrency acceptance has passed.
 */
internal class ScopedPurchaseInvitationClient(private val session: CloudSession) {
    data class Invitation(
        val invitationId: String,
        val sessionId: String,
        val bookName: String,
        val purchaseDate: String,
        val status: String,
        val revision: Long,
        val expiresAt: String
    )

    data class Task(
        val itemId: String,
        val name: String,
        val quantity: String,
        val unit: String,
        val status: String
    )

    private fun canonicalUuid(value: String): String =
        UUID.fromString(value).toString()

    private fun request(method: String, path: String, body: JSONObject? = null): String {
        require(path.startsWith("/api/v1/purchase-collab/")) {
            "Cross-book transport is limited to the invitation API"
        }
        val base = session.baseUrl.trim().trimEnd('/')
        require(base.startsWith("https://") || base.startsWith("http://")) {
            "Invalid ledger server URL"
        }
        val conn = (URL(base + path).openConnection() as HttpURLConnection)
        try {
            // Never follow redirects with an authorization bearer token.
            conn.instanceFollowRedirects = false
            conn.requestMethod = method
            conn.connectTimeout = 8_000
            conn.readTimeout = 12_000
            conn.setRequestProperty("Authorization", "Bearer ${session.token}")
            conn.setRequestProperty("Accept", "application/json")
            if (body != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                conn.outputStream.use { out ->
                    out.write(body.toString().toByteArray(Charsets.UTF_8))
                }
            }
            val status = conn.responseCode
            val payload = (if (status in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (status !in 200..299) {
                val detail = runCatching {
                    JSONObject(payload).optString("detail")
                }.getOrDefault("")
                throw CloudApiException(
                    status,
                    if (status == 401) "登录凭据已过期，请重新验证云端账号"
                    else if (status == 403 || status == 404 || status == 410)
                        "邀请无效、已撤销或已过期，请刷新"
                    else if (status == 409) "邀请版本已变化，请刷新"
                    else detail.take(160).ifBlank { "服务器返回 HTTP $status" }
                )
            }
            return payload
        } finally {
            conn.disconnect()
        }
    }

    /**
     * Fail closed on old servers, missing capabilities, or a malformed payload.
     * Call from Dispatchers.IO only.
     */
    fun isSupported(): Boolean {
        val info = JSONObject(request("GET", "/api/v1/purchase-collab/capabilities"))
        return info.optBoolean("enabled", false) &&
            info.optInt("version", 0) >= 1
    }

    fun listInvitations(): List<Invitation> {
        val rows = JSONArray(request("GET", "/api/v1/purchase-collab/invitations"))
        return (0 until minOf(rows.length(), 50)).mapNotNull { index ->
            val row = rows.optJSONObject(index) ?: return@mapNotNull null
            val id = row.optString("invitation_id")
            val sessionId = row.optString("session_id")
            val status = row.optString("status")
            val revision = row.optLong("revision", 0L)
            if (revision <= 0L || status !in setOf(
                    "PENDING", "ACCEPTED", "REJECTED", "REVOKED", "EXPIRED"
                )
            ) return@mapNotNull null
            runCatching {
                Invitation(
                    canonicalUuid(id),
                    canonicalUuid(sessionId),
                    row.optString("book_name").take(120),
                    row.optString("purchase_date"),
                    status,
                    revision,
                    row.optString("expires_at")
                )
            }.getOrNull()
        }
    }

    /** Server-side revision and recipient identity must be validated again. */
    fun respond(invitation: Invitation, accept: Boolean) {
        val action = if (accept) "accept" else "reject"
        request(
            "POST",
            "/api/v1/purchase-collab/invitations/${canonicalUuid(invitation.invitationId)}/$action",
            JSONObject().put("expected_revision", invitation.revision)
        )
    }

    /** Only fields from the server's invitee-safe projection are parsed. */
    fun listTasks(invitation: Invitation): List<Task> {
        val result = JSONObject(request(
            "GET",
            "/api/v1/purchase-collab/sessions/${canonicalUuid(invitation.sessionId)}/tasks"
        ))
        val rows = result.optJSONArray("tasks") ?: return emptyList()
        return (0 until minOf(rows.length(), 200)).mapNotNull { i ->
            val task = rows.optJSONObject(i) ?: return@mapNotNull null
            Task(
                itemId = task.optString("item_id").take(80),
                name = task.optString("fruit_name").take(160),
                quantity = task.opt("quantity")?.toString().orEmpty().take(30),
                unit = task.optString("unit").take(20),
                status = task.optString("status")
            )
        }
    }
}

package com.tianxian.fruit.sync

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

/** Shared purchase invitation transport; uses the signed-in account, never imports another ledger. */
internal class ScopedPurchaseInvitationClient(private val session: CloudSession) {
    data class Invitation(
        val invitationId: String,
        val sessionId: String,
        val bookName: String,
        val purchaseDate: String,
        val status: String,
        val revision: Long,
        val expiresAt: String,
        val inviterUserId: String = "",
        val recipientBookId: String? = null,
        val durationDays: Int = 1,
        val effective: Boolean? = null,
        val effectiveFrom: String? = null
    ) {
        fun covers(date: String): Boolean = SharedPurchasePeriodPolicy.covers(purchaseDate, durationDays, date)
        fun effectiveOn(date: String): Boolean = status == "ACCEPTED" && effective != false &&
            (effectiveFrom == null || effectiveFrom <= date)
    }

    private fun canonicalUuid(value: String): String =
        UUID.fromString(value).toString()

    internal fun request(method: String, path: String, body: JSONObject? = null): String {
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
     * V77 scopes owner invitation controls to the *current* enrolled book.
     * A global collaboration capability alone is insufficient.
     * Old servers fail closed (no local name-prefix fallback).
     */
    fun isOwnerInviteSupported(hostBookId: String): Boolean = try {
        val bookId = canonicalUuid(hostBookId)
        val info = JSONObject(request(
            "GET",
            "/api/v1/purchase-collab/owner-invite-capabilities?host_book_id=${bookId}"
        ))
        info.optInt("version", 0) >= 5 &&
            info.optBoolean("owner_invite_enabled", false)
    } catch (error: CloudApiException) {
        if (error.statusCode == 404 || error.statusCode == 503) false
        else throw error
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
                    row.optString("expires_at"),
                    row.optString("inviter_user_id"),
                    row.optString("recipient_book_id").takeIf { it.isNotBlank() && it != "null" },
                    row.optInt("duration_days", 1),
                    row.opt("effective") as? Boolean,
                    row.optString("effective_from").takeIf { runCatching { java.time.LocalDate.parse(it).toString() == it }.getOrDefault(false) }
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
}

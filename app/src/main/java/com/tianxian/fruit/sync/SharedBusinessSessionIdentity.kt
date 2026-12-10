package com.tianxian.fruit.sync

import android.util.Base64
import org.json.JSONObject

// Local cache scope only. Server continues to validate token signature and authorization.
private fun sharedBusinessClaims(session: CloudSession): JSONObject? = runCatching {
    val tokenParts = session.token.split('.')
    require(tokenParts.size == 3)
    JSONObject(String(Base64.decode(tokenParts[1], Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING), Charsets.UTF_8))
}.getOrNull()

internal fun sharedBusinessSessionKey(session: CloudSession): String? = runCatching {
    val c = sharedBusinessClaims(session) ?: return null
    listOf(session.baseUrl, SharedBusinessResetPolicy.uuid(c.getString("sub")),
        c.getLong("uv").toString(), c.getString("did"), c.getLong("dv").toString()).joinToString("\n")
}.getOrNull()

internal fun sharedBusinessSessionUnexpired(session: CloudSession): Boolean =
    runCatching { (sharedBusinessClaims(session)?.getLong("exp") ?: 0L) > System.currentTimeMillis() / 1000 }.getOrDefault(false)

// This is a local consistency check only, not a substitute for server signature validation.
internal fun sharedBusinessTokenDeviceId(session: CloudSession): String? =
    sharedBusinessClaims(session)?.optString("did")?.takeIf { it.isNotBlank() }

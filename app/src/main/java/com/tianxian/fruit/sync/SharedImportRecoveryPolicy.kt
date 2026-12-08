package com.tianxian.fruit.sync

import java.security.MessageDigest

/** A wakeup scope is not a credential or permission. Session changes and
 * ordinary sync admission must still be checked in the current process. */
internal object SharedImportRecoveryPolicy {
    enum class Decision { DONE, RETRY, EXHAUSTED }
    const val maxAttempts = 24
    fun canRetry(attempt: Int): Boolean = attempt >= 0 && attempt < maxAttempts - 1
    fun scope(base: String, username: String, loginEpoch: String, bookId: String): String =
        MessageDigest.getInstance("SHA-256").digest(
            listOf(base, username, loginEpoch, bookId)
                .joinToString("") { "${it.length}:$it" }.toByteArray(Charsets.UTF_8)
        ).joinToString("") { "%02x".format(it) }
}

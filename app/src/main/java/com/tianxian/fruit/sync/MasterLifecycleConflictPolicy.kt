package com.tianxian.fruit.sync

/** Only a structured conflict for the exact sent master row is reviewable. */
internal object MasterLifecycleConflictPolicy {
    fun matches(code: String, table: String, syncId: String, incomingVersion: Long,
                serverVersion: Long, exactSentIdentity: Boolean): Boolean =
        code == "MASTER_LIFECYCLE_CONFLICT" &&
            table in setOf("fruit", "store", "partner") &&
            syncId.isNotBlank() && incomingVersion > 0 && serverVersion > 0 && exactSentIdentity
}

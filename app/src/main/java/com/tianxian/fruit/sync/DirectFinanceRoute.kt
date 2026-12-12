package com.tianxian.fruit.sync

/** Mode admission only. The database fence remains the final protection if a
 * different device cuts over after a LEGACY response. Never guess on failures. */
internal enum class DirectFinanceRoute {
    LEGACY, DIRECT, BLOCK;
    companion object {
        fun choose(cloud: Boolean, mode: DirectBusinessV115.Mode?, directSeen: Boolean): DirectFinanceRoute {
            if (!cloud) return LEGACY
            if (mode == DirectBusinessV115.Mode.DIRECT) return DIRECT
            if (mode == DirectBusinessV115.Mode.LEGACY && !directSeen) return LEGACY
            return BLOCK
        }
    }
}

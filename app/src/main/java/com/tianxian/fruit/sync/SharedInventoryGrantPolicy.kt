package com.tianxian.fruit.sync

/** The UI is not an authorization authority. It only presents the server's
 * current exact action list and revision; every mutation is server-validated. */
internal object SharedInventoryGrantPolicy {
    data class Grant(val peer: String, val direction: String, val state: String,
                     val revision: Long, val acceptedDay: String?, val actions: List<String>)
    data class Management(val book: String, val peers: Map<String, String>, val grants: List<Grant>)
    data class Change(val source: String, val recipient: String, val action: String, val expectedRevision: Long)

    private fun allowed(direction: String, state: String): Set<String> = when (state) {
        "NONE", "REVOKED", "REJECTED" -> if (direction == "OUTGOING") setOf("invite") else emptySet()
        "PENDING" -> if (direction == "OUTGOING") setOf("revoke") else setOf("accept", "reject", "revoke")
        "ACTIVE" -> setOf("revoke")
        else -> error("Invalid grant state")
    }

    fun validate(expectedBook: String, value: Management): Management {
        require(SharedInventorySnapshot.uuid(expectedBook) == value.book)
        value.peers.forEach { (id, name) ->
            require(SharedInventorySnapshot.uuid(id) != expectedBook && name.isNotBlank() && name.length <= 160)
        }
        val seen = hashSetOf<Pair<String, String>>()
        value.grants.forEach { g ->
            require(g.peer in value.peers && g.direction in setOf("INCOMING", "OUTGOING"))
            require(seen.add(g.peer to g.direction))
            require(g.state in setOf("NONE", "PENDING", "ACTIVE", "REVOKED", "REJECTED"))
            require(if (g.state == "NONE") g.direction == "OUTGOING" && g.revision == 0L else g.revision > 0L)
            require((g.state == "ACTIVE") == (g.acceptedDay != null))
            g.acceptedDay?.let { SharedInventorySnapshot.day(it) }
            require(g.actions.size == g.actions.toSet().size)
            require(g.actions.toSet() == allowed(g.direction, g.state))
        }
        require(value.peers.keys.all { it to "OUTGOING" in seen })
        return value
    }

    fun change(value: Management, peer: String, direction: String, action: String): Change {
        validate(value.book, value)
        val grant = value.grants.single { it.peer == peer && it.direction == direction }
        require(action in grant.actions)
        val outgoing = direction == "OUTGOING"
        return Change(if (outgoing) value.book else peer, if (outgoing) peer else value.book,
            action, grant.revision)
    }
}

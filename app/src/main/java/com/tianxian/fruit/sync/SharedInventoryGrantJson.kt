package com.tianxian.fruit.sync

import org.json.JSONObject

internal object SharedInventoryGrantJson {
    fun decode(expectedBook: String, raw: JSONObject): SharedInventoryGrantPolicy.Management {
        val peerArray = raw.getJSONArray("peers")
        val labels = raw.optJSONObject("book_labels")
        val peers = linkedMapOf<String, String>()
        for (i in 0 until peerArray.length()) {
            val peer = SharedInventorySnapshot.uuid(peerArray.get(i) as String)
            val label = if (labels != null) labels.get(peer) as String else "账本 " + peer.takeLast(8)
            require(peers.put(peer, label) == null)
        }
        require(labels == null || labels.keys().asSequence().toSet() == peers.keys)
        val array = raw.getJSONArray("grants")
        val grants = (0 until array.length()).map { i ->
            val row = array.getJSONObject(i)
            val actions = row.getJSONArray("actions")
            val revision = when (val v = row.get("revision")) {
                is Int -> v.toLong()
                is Long -> v
                else -> error("Invalid grant revision")
            }
            SharedInventoryGrantPolicy.Grant(
                row.get("peer_book_id") as String, row.get("direction") as String,
                row.get("state") as String, revision,
                if (row.get("accepted_day") == JSONObject.NULL) null else row.get("accepted_day") as String,
                (0 until actions.length()).map { actions.get(it) as String }
            )
        }
        return SharedInventoryGrantPolicy.validate(expectedBook,
            SharedInventoryGrantPolicy.Management(raw.get("book_id") as String, peers, grants))
    }

    fun encode(change: SharedInventoryGrantPolicy.Change): JSONObject = JSONObject().apply {
        put("source_book", change.source)
        put("recipient_book", change.recipient)
        put("action", change.action)
        put("expected_revision", change.expectedRevision)
    }
}

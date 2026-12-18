package com.tianxian.fruit.data

/** Resolve only active, uniquely identified local products; never create or reactivate. */
internal fun AppDatabase.sharedInventoryImportFruits(): Map<String, FruitOption> =
    readableDatabase.rawQuery(
        "SELECT sync_id,id,name,default_unit FROM fruit WHERE enabled=1 AND deleted=0 AND TRIM(name)<>'总价'",
        null
    ).use { cursor ->
        val result = linkedMapOf<String, FruitOption>()
        val ambiguous = hashSetOf<String>()
        while (cursor.moveToNext()) {
            val sid = cursor.getString(0).orEmpty()
            if (sid.isBlank() || sid in ambiguous) continue
            if (result.put(sid, FruitOption(cursor.getLong(1), cursor.getString(2),
                    cursor.getString(3))) != null) {
                result.remove(sid)
                ambiguous.add(sid)
            }
        }
        result
    }

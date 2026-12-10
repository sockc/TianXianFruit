package com.tianxian.fruit.data

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

/** Local-only transport state. Not a syncable table and never a ledger payload field. */
data class BusinessInitialShareChoice(val book:String,val sessionKey:String,val day:String,val enabled:Boolean) {
    init { require(book.isNotBlank() && sessionKey.isNotBlank() && LocalDate.parse(day).toString()==day) }
}

internal data class BusinessInitialShareIntent(val recordId:String,val choice:BusinessInitialShareChoice,
    val request:String?,val localIds:List<Long>)

internal object BusinessInitialShareStore {
    private const val TABLE="local_business_initial_share_v107"
    fun ensure(db:SQLiteDatabase) {
        db.execSQL("""CREATE TABLE IF NOT EXISTS $TABLE(
            record_id TEXT PRIMARY KEY NOT NULL,book TEXT NOT NULL,session_key TEXT NOT NULL,
            day TEXT NOT NULL,enabled INTEGER NOT NULL CHECK(enabled IN (0,1)),
            request_json TEXT,local_ids TEXT)""")
    }
    fun insert(db:SQLiteDatabase,sid:String,choice:BusinessInitialShareChoice) {
        check(db.inTransaction())
        ensure(db)
        db.insertOrThrow(TABLE,null,ContentValues().apply {
            put("record_id",sid);put("book",choice.book);put("session_key",choice.sessionKey)
            put("day",choice.day);put("enabled",if(choice.enabled) 1 else 0)
        })
    }
    fun read(db:SQLiteDatabase,sid:String):BusinessInitialShareIntent? {
        return db.rawQuery("SELECT book,session_key,day,enabled,request_json,local_ids FROM $TABLE WHERE record_id=?",arrayOf(sid)).use { c ->
            if(!c.moveToFirst()) null else {
                val request=if(c.isNull(4)) null else c.getString(4)
                val ids=if(c.isNull(5)) emptyList() else JSONArray(c.getString(5)).let { a -> (0 until a.length()).map { a.getLong(it) } }
                check((request==null)==ids.isEmpty() && ids.all { it>0L } && ids.distinct().size==ids.size)
                BusinessInitialShareIntent(sid,BusinessInitialShareChoice(c.getString(0),c.getString(1),c.getString(2),c.getInt(3)==1),request,ids)
            }
        }
    }
    fun seal(db:SQLiteDatabase,intent:BusinessInitialShareIntent,request:JSONObject,ids:List<Long>):BusinessInitialShareIntent {
        check(db.inTransaction() && intent.request==null && ids.isNotEmpty())
        check(ids.all { it>0L } && ids.distinct().size==ids.size)
        val json=request.toString()
        check(db.update(TABLE,ContentValues().apply {
            put("request_json",json);put("local_ids",JSONArray(ids).toString())
        },"record_id=? AND request_json IS NULL",arrayOf(intent.recordId))==1)
        return intent.copy(request=json,localIds=ids)
    }
    fun finish(db:SQLiteDatabase,intent:BusinessInitialShareIntent) {
        check(db.inTransaction() && intent.request!=null && intent.localIds.isNotEmpty())
        check(read(db,intent.recordId)==intent) { "初始共享待确认请求变化" }
        for(id in intent.localIds) {
            db.execSQL("UPDATE sync_change_log SET uploaded=1 WHERE id=? AND table_name='store_daily_record' AND record_sync_id=?",
                arrayOf<Any>(id,intent.recordId))
        }
        check(db.delete(TABLE,"record_id=?",arrayOf(intent.recordId))==1)
    }
    fun changeUnsealed(db:SQLiteDatabase,sid:String,book:String,sessionKey:String,enabled:Boolean):Boolean {
        check(db.inTransaction())
        return db.update(TABLE,ContentValues().apply { put("enabled",if(enabled) 1 else 0) },
            "record_id=? AND book=? AND session_key=? AND request_json IS NULL",
            arrayOf(sid,book,sessionKey))==1
    }
}

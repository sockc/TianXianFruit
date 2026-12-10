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
    val request:String?,val localIds:List<Long>,val proofCursor:Long=0)

internal object BusinessInitialShareStore {
    private const val TABLE="local_business_initial_share_v107"
    fun ensure(db:SQLiteDatabase) {
        db.execSQL("""CREATE TABLE IF NOT EXISTS $TABLE(
            record_id TEXT PRIMARY KEY NOT NULL,book TEXT NOT NULL,session_key TEXT NOT NULL,
            day TEXT NOT NULL,enabled INTEGER NOT NULL CHECK(enabled IN (0,1)),
            request_json TEXT,local_ids TEXT,proof_cursor INTEGER NOT NULL DEFAULT 0)""")
        val columns=db.rawQuery("PRAGMA table_info($TABLE)",null).use { c ->
            buildSet { while(c.moveToNext()) add(c.getString(1)) }
        }
        if("proof_cursor" !in columns) db.execSQL("ALTER TABLE $TABLE ADD COLUMN proof_cursor INTEGER NOT NULL DEFAULT 0")
        db.execSQL("""CREATE TABLE IF NOT EXISTS local_business_initial_share_review_v107(
            record_id TEXT PRIMARY KEY NOT NULL,book TEXT NOT NULL,session_key TEXT NOT NULL,day TEXT NOT NULL)""")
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
        return db.rawQuery("SELECT book,session_key,day,enabled,request_json,local_ids,proof_cursor FROM $TABLE WHERE record_id=?",arrayOf(sid)).use { c ->
            if(!c.moveToFirst()) null else {
                val request=if(c.isNull(4)) null else c.getString(4)
                val ids=if(c.isNull(5)) emptyList() else JSONArray(c.getString(5)).let { a -> (0 until a.length()).map { a.getLong(it) } }
                check((request==null)==ids.isEmpty() && ids.all { it>0L } && ids.distinct().size==ids.size)
                BusinessInitialShareIntent(sid,BusinessInitialShareChoice(c.getString(0),c.getString(1),c.getString(2),c.getInt(3)==1),request,ids,c.getLong(6).also { check(it>=0) })
            }
        }
    }
    fun seal(db:SQLiteDatabase,intent:BusinessInitialShareIntent,request:JSONObject,ids:List<Long>,proofCursor:Long):BusinessInitialShareIntent {
        check(db.inTransaction() && intent.request==null && ids.isNotEmpty())
        check(ids.all { it>0L } && ids.distinct().size==ids.size && proofCursor>=0)
        val json=request.toString()
        check(db.update(TABLE,ContentValues().apply {
            put("request_json",json);put("local_ids",JSONArray(ids).toString());put("proof_cursor",proofCursor)
        },"record_id=? AND request_json IS NULL",arrayOf(intent.recordId))==1)
        return intent.copy(request=json,localIds=ids,proofCursor=proofCursor)
    }
    fun finish(db:SQLiteDatabase,intent:BusinessInitialShareIntent,review:Boolean=false) {
        check(db.inTransaction() && intent.request!=null && intent.localIds.isNotEmpty())
        check(read(db,intent.recordId)==intent) { "初始共享待确认请求变化" }
        for(id in intent.localIds) {
            db.execSQL("UPDATE sync_change_log SET uploaded=1 WHERE id=? AND table_name='store_daily_record' AND record_sync_id=?",
                arrayOf<Any>(id,intent.recordId))
        }
        if(review) db.insertWithOnConflict("local_business_initial_share_review_v107",null,ContentValues().apply {
            put("record_id",intent.recordId);put("book",intent.choice.book);put("session_key",intent.choice.sessionKey);put("day",intent.choice.day)
        },SQLiteDatabase.CONFLICT_REPLACE).also { check(it!=-1L) }
        check(db.delete(TABLE,"record_id=?",arrayOf(intent.recordId))==1)
    }
    fun needsReview(db:SQLiteDatabase,sid:String,book:String,sessionKey:String):Boolean =
        db.rawQuery("SELECT 1 FROM local_business_initial_share_review_v107 WHERE record_id=? AND book=? AND session_key=?",arrayOf(sid,book,sessionKey)).use { it.moveToFirst() }
    fun clearReview(db:SQLiteDatabase,sid:String,book:String,sessionKey:String) {
        db.delete("local_business_initial_share_review_v107","record_id=? AND book=? AND session_key=?",arrayOf(sid,book,sessionKey))
    }
    fun changeUnsealed(db:SQLiteDatabase,sid:String,book:String,sessionKey:String,enabled:Boolean):Boolean {
        check(db.inTransaction())
        return db.update(TABLE,ContentValues().apply { put("enabled",if(enabled) 1 else 0) },
            "record_id=? AND book=? AND session_key=? AND request_json IS NULL",
            arrayOf(sid,book,sessionKey))==1
    }
}

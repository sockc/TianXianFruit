package com.tianxian.fruit.sync

import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.security.MessageDigest
import org.json.JSONObject

/** Durable candidate operation journal. No access token or copied business record stored. */
internal class DirectBusinessV115Journal(context: Context) : DirectBusinessV115Operations.Journal {
    private val directory=File(context.applicationContext.noBackupFilesDir,"direct-business-v115-operations")
    companion object { private val lock=Any() }
    private fun file(s:DirectBusinessV115.Scope):AtomicFile {
        val key=MessageDigest.getInstance("SHA-256").digest(listOf(s.sessionKey,s.book,s.device).joinToString("\n").toByteArray(Charsets.UTF_8)).joinToString(""){ "%02x".format(it) }
        check(directory.isDirectory || directory.mkdirs()) { "DIRECT_JOURNAL_DIRECTORY" }
        return AtomicFile(File(directory,"$key.json"))
    }
    override fun load(scope:DirectBusinessV115.Scope):DirectBusinessV115.Pending?=synchronized(lock) {
        val f=file(scope)
        // AtomicFile.openRead restores recoverable backup. Do not silently
        // treat a corrupt record as an absent command.
        if(!f.baseFile.exists() && !File(f.baseFile.path+".bak").exists() && !File(f.baseFile.path+".new").exists()) return@synchronized null
        val j=JSONObject(String(f.readFully(),Charsets.UTF_8))
        val original=DirectBusinessV115.Scope(j.getString("session"),j.getString("book"),j.getString("day"),j.getString("device"))
        val body=DirectBusinessV115Json.response(j.getJSONObject("body"))
        DirectBusinessV115.Pending(original,j.getString("endpoint"),j.getString("operation"),j.getString("kind"),body).also {
            check(DirectBusinessV115.canRecover(scope,it)) { "DIRECT_JOURNAL_SCOPE" }
        }
    }
    override fun save(pending:DirectBusinessV115.Pending)=synchronized(lock) {
        check(load(pending.scope)==null) { "DIRECT_OPERATION_PENDING" }
        val s=pending.scope
        val data=JSONObject().put("session",s.sessionKey).put("book",s.book).put("day",s.day).put("device",s.device)
            .put("endpoint",pending.endpoint).put("operation",pending.operationId).put("kind",pending.kind)
            .put("body",DirectBusinessV115Json.body(pending.body)).toString().toByteArray(Charsets.UTF_8)
        val f=file(s);val out=f.startWrite()
        try { out.write(data);out.fd.sync();f.finishWrite(out) } catch(t:Throwable) { f.failWrite(out);throw t }
        // org.json decodes small integers as Int, so validate canonical wire
        // bytes instead of comparing mixed JVM numeric wrapper types.
        val actual=load(s) ?: error("DIRECT_JOURNAL_READBACK_FAILED")
        check(actual.operationId==pending.operationId && actual.kind==pending.kind && actual.endpoint==pending.endpoint)
    }
    override fun clear(pending:DirectBusinessV115.Pending)=synchronized(lock) {
        val saved=load(pending.scope) ?: error("DIRECT_OPERATION_NOT_PENDING")
        check(saved.operationId==pending.operationId && saved.scope==pending.scope && saved.kind==pending.kind && saved.endpoint==pending.endpoint)
        file(pending.scope).delete()
        check(load(pending.scope)==null) { "DIRECT_JOURNAL_CLEAR_FAILED" }
    }
}

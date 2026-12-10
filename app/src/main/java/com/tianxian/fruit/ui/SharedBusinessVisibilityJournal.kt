package com.tianxian.fruit.ui

import android.content.Context
import android.util.AtomicFile
import com.tianxian.fruit.sync.VisibilityIntent
import org.json.JSONArray
import java.io.File
import java.io.FileNotFoundException
import java.security.MessageDigest

/** Account/book scoped and atomic. A failed write must not start a network mutation. */
internal class SharedBusinessVisibilityJournal(context:Context,identity:String,private val book:String) {
    private val hash=MessageDigest.getInstance("SHA-256").digest(identity.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it.toInt() and 255) }
    private val file=AtomicFile(File(context.noBackupFilesDir,"shared-visibility-queue/$hash.json"))
    private val lock=locks.getOrPut(identity) { Any() }
    fun read():List<VisibilityIntent> = synchronized(lock) {
        val bytes=try { file.readFully() } catch(e:FileNotFoundException) {
            if(file.baseFile.exists() || File(file.baseFile.path+".bak").exists()) throw e
            return@synchronized emptyList()
        }
        val a=JSONArray(bytes.toString(Charsets.UTF_8))
        val rows=(0 until a.length()).map { VisibilityIntent.read(a.getJSONObject(it)) }
        require(rows.size<=1000 && rows.all { it.book==book } && rows.map { it.key }.distinct().size==rows.size)
        rows
    }
    private fun write(rows:List<VisibilityIntent>) {
        val parent=requireNotNull(file.baseFile.parentFile)
        check(parent.exists() || parent.mkdirs())
        val bytes=JSONArray().apply { rows.forEach { put(it.json()) } }.toString().toByteArray(Charsets.UTF_8)
        val stream=file.startWrite()
        try { stream.write(bytes);file.finishWrite(stream) }
        catch(e:Exception) { file.failWrite(stream);throw e }
    }
    fun add(intent:VisibilityIntent)=synchronized(lock) {
        require(intent.book==book && intent.error.isEmpty())
        val rows=read()
        require(rows.size<1000 && rows.none { it.key==intent.key })
        write(rows+intent)
    }
    fun finish(intent:VisibilityIntent,error:String?=null)=synchronized(lock) {
        val rows=read()
        if(rows.none { it==intent }) return@synchronized
        write(rows.mapNotNull { if(it!=intent) it else error?.let { reason -> it.copy(error=reason) } })
    }
    fun discardFailed()=synchronized(lock) { write(read().filter { it.error.isEmpty() }) }
    companion object {
        private val locks=java.util.concurrent.ConcurrentHashMap<String,Any>()
    }
}

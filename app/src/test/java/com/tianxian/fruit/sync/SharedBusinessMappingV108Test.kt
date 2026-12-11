package com.tianxian.fruit.sync

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class SharedBusinessMappingV108Test {
    private fun raw()=JSONObject("""{"mapping_only":true,"source_book_id":"source","recipient_book_id":"recipient","business_day":"2026-12-10","grant_revision":3,"held_count":0,"rows":[{"kind":"LOCATION","source_sync_id":"location-a","source_name":"高山","target_sync_id":null,"revision":0,"status":"MAPPING_REQUIRED","suggested_target_sync_id":"location-b"},{"kind":"COLLECTOR","source_sync_id":"collector-a","source_name":"子琳","target_sync_id":"collector-b","revision":2,"status":"MAPPED","suggested_target_sync_id":null}],"targets":{"LOCATION":[{"sync_id":"location-b","name":"新市地铁口"}],"COLLECTOR":[{"sync_id":"collector-b","name":"子琳"}]}}""")
    private fun parse(o:JSONObject=raw())=SharedBusinessMappingV108.parse(o,"source","recipient","2026-12-10",3)
    @Test fun pendingAndConfirmedSuggestion() {
        val s=parse()
        assertEquals(1,s.pending)
        assertNull(s.rows[0].target)
        assertEquals("location-b",s.rows[0].suggestion)
        val body=SharedBusinessMappingV108.change(s,s.rows[0],s.targets.getValue("LOCATION").single())
        assertEquals("location-a",body.getString("source_sync_id"))
        assertEquals("location-b",body.getString("target_sync_id"))
        assertEquals(0L,body.getLong("expected_revision"))
        assertEquals(3L,body.getLong("grant_revision"))
        assertFalse(body.has("revenue"))
    }
    @Test(expected=IllegalArgumentException::class) fun wrongRecipient() {
        parse(raw().put("recipient_book_id","other"))
    }
    @Test(expected=IllegalArgumentException::class) fun wrongDay() {
        parse(raw().put("business_day","2026-12-11"))
    }
    @Test(expected=IllegalArgumentException::class) fun staleGrant() {
        parse(raw().put("grant_revision",2))
    }
    @Test(expected=IllegalArgumentException::class) fun duplicateSource() {
        val o=raw();val a=o.getJSONArray("rows");a.put(a.getJSONObject(0));parse(o)
    }
    @Test(expected=IllegalArgumentException::class) fun wrongKindTarget() {
        val s=parse()
        SharedBusinessMappingV108.change(s,s.rows[0],s.targets.getValue("COLLECTOR").single())
    }
    @Test(expected=IllegalArgumentException::class) fun invalidMappedTarget() {
        val o=raw();o.getJSONArray("rows").getJSONObject(1).put("target_sync_id","missing");parse(o)
    }
    @Test(expected=IllegalArgumentException::class) fun ownerChangedCannotSave() {
        val o=raw();o.getJSONArray("rows").getJSONObject(0).put("status","OWNER_CHANGED")
        val s=parse(o)
        SharedBusinessMappingV108.change(s,s.rows[0],s.targets.getValue("LOCATION").single())
    }
}

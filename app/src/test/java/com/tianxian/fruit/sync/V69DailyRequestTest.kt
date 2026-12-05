package com.tianxian.fruit.sync

import org.junit.Assert.*
import org.junit.Test

class V69DailyRequestTest {
    private val scope = V69DailyRequest.Scope("https://example.test","ios",
        "11111111-2222-3333-4444-555555555555","test-device-001")
    private val request = V69DailyRequest(scope,"aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee","2026-12-05",3,
        "a".repeat(64),"b".repeat(64))
    @Test fun exactCanonicalAndStableHash() {
        assertTrue(request.valid())
        assertEquals("{\"account\":\"ios\",\"book_id\":\"11111111-2222-3333-4444-555555555555\",\"date\":\"2026-12-05\",\"device_id\":\"test-device-001\",\"expected_cursor\":3,\"expected_schedule_digest\":\"" +
            "a".repeat(64) + "\",\"expected_source_hash\":\"" + "b".repeat(64) +
            "\",\"operation_id\":\"aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee\",\"protocol_version\":1}", request.body)
        assertEquals(request.requestHash,request.copy().requestHash)
        assertNotEquals(request.requestHash,request.copy(cursor=4).requestHash)
        assertNotEquals(request.requestHash,request.copy(digest="c".repeat(64)).requestHash)
    }
    @Test fun exactScopeAndUnicode() {
        assertNotEquals(scope.key,scope.copy(account="other").key)
        assertNotEquals(scope.key,scope.copy(server="https://other.test").key)
        assertNotEquals(scope.key,scope.copy(device="other-device").key)
        assertNotEquals(scope.key,scope.copy(book="aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee").key)
        assertEquals("\"甲/乙\\\"\\n\"",V69DailyRequest.quote("甲/乙\"\n"))
        assertFalse(request.copy(date="2026-02-29").valid())
        assertFalse(request.copy(cursor=-1).valid())
        assertFalse(request.copy(sourceHash="bad").valid())
    }
    @Test fun operationIdAllocatedOnlyForNewRequest() {
        val a = V69DailyRequest.create(scope,request.date,request.cursor,request.digest,request.sourceHash)
        val b = V69DailyRequest.create(scope,request.date,request.cursor,request.digest,request.sourceHash)
        assertNotEquals(a.operationId,b.operationId)
        assertEquals(a.body,a.copy().body)
    }
}

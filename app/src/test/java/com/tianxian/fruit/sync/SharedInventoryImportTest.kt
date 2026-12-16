package com.tianxian.fruit.sync

import java.math.BigDecimal
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Test

class SharedInventoryImportTest {
    private val a = "00000000-0000-0000-0000-000000000001"
    private val b = "00000000-0000-0000-0000-000000000002"
    private val c = "00000000-0000-0000-0000-000000000003"
    private val day = "2026-12-17"
    private fun arr(vararg values: Any): JSONArray = JSONArray().apply { values.forEach { put(it) } }
    private fun product(id: String = "red", unit: String = "件", quantity: String = "0",
                        members: JSONArray = arr(a,b), complete: Boolean = true) =
        JSONObject().put("mapped_product_id",id).put("unit",unit).put("known_remaining",quantity)
            .put("counted_books",members).put("complete",complete)
    private fun raw(products: JSONArray = arr(product()), date: Any = "2026-12-16") =
        JSONObject().put("schema_version",1).put("book_id",a).put("purchase_day",day)
            .put("reference_day",date).put("products",products).put("source_books",arr(a,b))
            .put("counted_sources",arr(a,b)).put("skipped_unmapped",0).put("complete",true)
    private fun decode(value: JSONObject) = SharedInventoryImport.decode(value,a,day)
    private fun rejected(block: () -> Unit) { check(runCatching(block).isFailure) }

    @Test fun sourceSelection() {
        val personal = SharedInventoryImport.Mode.PERSONAL
        val shared = SharedInventoryImport.Mode.SHARED
        val unknown = SharedInventoryImport.Mode.UNVERIFIED
        check(SharedInventoryImport.mode(false,true,false) == personal)
        check(SharedInventoryImport.mode(true,false,false) == personal)
        check(SharedInventoryImport.mode(true,false,true) == shared)
        check(SharedInventoryImport.mode(true,true,false) == unknown)
        check(SharedInventoryImport.mode(true,true,true) == unknown)
    }

    @Test fun countedZeroAndUnitIsolation() {
        val r = decode(raw(arr(product(),product(unit="斤",quantity="2.5"))))
        check(r.day == "2026-12-16" && r.products.size == 2)
        check(r.products.first().remaining == BigDecimal.ZERO)
        check(r.products.last().remaining == BigDecimal("2.5"))
    }

    @Test fun partialReferenceDoesNotBecomeComplete() {
        val r = decode(raw(arr(product(quantity="3",members=arr(b),complete=false)))
            .put("counted_sources",arr(b)).put("complete",false).put("skipped_unmapped",1))
        check(!r.complete && !r.products.single().complete && r.skipped == 1)
    }

    @Test fun noSharedSourceOrNoDateCannotReturnProducts() {
        rejected { decode(raw().put("counted_sources",arr(a))) }
        rejected { decode(raw().put("source_books",arr(a))) }
        rejected { decode(raw(date=JSONObject.NULL)) }
        val empty = decode(raw(arr(),JSONObject.NULL).put("counted_sources",arr()).put("complete",false))
        check(empty.day == null && empty.products.isEmpty())
    }

    @Test fun displayRetainsKnownPartialAndCountedZeroWithoutGuessingLocalIdentity() {
        val reference = SharedInventoryImport.Reference("2026-12-16", listOf(
            SharedInventoryImport.Product("red","件",BigDecimal.ZERO,true),
            SharedInventoryImport.Product("red","斤",BigDecimal("2.50"),false),
            SharedInventoryImport.Product("unmatched","件",BigDecimal("9"),true)
        ),0,false)
        val values = SharedInventoryImport.displayQuantities(reference,mapOf("red" to 1L))
        check(values.size == 2)
        check(values.getValue(1L to "件").text("件") == "0件")
        check(values.getValue(1L to "斤").text("斤") == "2.5斤（已知）")
        check(SharedInventoryImport.displayQuantities(reference,mapOf("red" to 1L,"alias" to 1L)).isEmpty())
        check(SharedInventoryImport.displayQuantities(reference,mapOf("red" to 0L)).isEmpty())
    }

    @Test fun wrongScopeDuplicateIdentityAndInvalidQuantityRejected() {
        rejected { decode(raw().put("book_id",b)) }
        rejected { decode(raw().put("purchase_day","2026-12-16")) }
        rejected { decode(raw(date=day)) }
        rejected { decode(raw(arr(product(),product()))) }
        rejected { decode(raw(arr(product(quantity="-1")))) }
        rejected { decode(raw(arr(product(members=arr(a,c))))) }
        rejected { decode(raw(arr(product(members=arr(a),complete=true)))) }
    }
}

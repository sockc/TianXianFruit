import importlib.util
from pathlib import Path
import sys
import unittest
from datetime import datetime, timezone
from uuid import UUID

P = Path(__file__).resolve().parents[1] / "server-tools/shared-inventory/reference_projection.py"
spec = importlib.util.spec_from_file_location("stock_projection", P)
m = importlib.util.module_from_spec(spec)
sys.modules[spec.name] = m
spec.loader.exec_module(m)
A, B, C = (str(UUID(int=n)) for n in (1, 2, 3))
DAY = "2026-12-16"
NOW = datetime(2026, 12, 16, tzinfo=timezone.utc)

def grant(source=B, target=A, **overrides):
    d = dict(source_book_id=source, recipient_book_id=target, revision=1,
             starts_on=DAY, active=True, can_view=True)
    d.update(overrides)
    return m.Grant(**d)

def fruit(book=B, fid=1, sid="product-b"):
    return m.Record(book, "fruit", sid, {"id": fid}, False, NOW)

def stock(book=B, qty="0", sid="stock-b", **overrides):
    p = dict(date=DAY, fruit_id=1, fruit_name="红提", unit="件", remaining_quantity=qty)
    p.update(overrides)
    return m.Record(book, "inventory_snapshot", sid, p, False, NOW)

class SharedInventoryReferenceProjectionTest(unittest.TestCase):
    def test_explicit_grant_only_and_history_boundary(self):
        grants = [grant(), grant(C, B), grant(C, active=False)]
        self.assertEqual(set(m.permitted_sources(A, DAY, grants)), {B})
        self.assertEqual(m.permitted_sources(A, "2026-12-15", grants), {})
        self.assertEqual(m.permitted_sources(A, DAY, [grant(can_view=False)]), {})
        self.assertEqual(m.permitted_sources(A, DAY, [grant(active=False)]), {})

    def test_saved_zero_is_not_missing_and_no_finance_fields(self):
        result = m.project_saved(A, DAY, [grant()], [fruit(), stock()])[0]
        self.assertEqual(result["status"], "SAVED_ROWS")
        self.assertEqual(result["items"][0]["remaining"], "0")
        self.assertTrue(result["items"][0]["counted"])
        self.assertFalse(result["can_edit"])
        self.assertEqual(m.project_saved(A, DAY, [grant()], [fruit()])[0]["status"], "NO_SAVED_ROWS")
        self.assertEqual(m.project_saved(A, DAY, [grant()], [fruit(), stock(date="2026-12-15")])[0]["items"], [])
        self.assertNotIn("cost", result["items"][0])

    def test_permission_contract_not_hardcoded(self):
        result = m.project_saved(A, DAY, [grant(can_edit=True)], [fruit(), stock()])[0]
        self.assertTrue(result["can_edit"])

    def test_unauthorized_row_cannot_be_returned(self):
        with self.assertRaisesRegex(ValueError, "RECORD_SCOPE"):
            m.project_saved(A, DAY, [grant()], [fruit(C)])
        with self.assertRaisesRegex(ValueError, "RECORD_SCOPE"):
            m.project_saved(A, DAY, [], [fruit()])

    def test_bad_identity_or_quantity_is_unavailable_not_zero(self):
        for rows in ([stock()], [fruit(), stock(qty="-1")],
                     [fruit(), stock(qty="NaN")],
                     [fruit(), stock(), stock(sid="other")],
                     [fruit(), fruit(sid="alias"), stock()]):
            result = m.project_saved(A, DAY, [grant()], rows)[0]
            self.assertEqual(result["status"], "UNAVAILABLE")
            self.assertEqual(result["items"], [])

    def test_own_and_other_remain_separate_and_deleted_rows_excluded(self):
        from dataclasses import replace
        result = m.project_saved(A, DAY, [grant()], [
            fruit(A, sid="product-a"), stock(A, qty="2", sid="stock-a"),
            fruit(), stock(qty="4.00"), replace(stock(sid="deleted"), deleted=True),
        ], own=True)
        self.assertEqual([x["items"][0]["remaining"] for x in result], ["2", "4"])
        self.assertNotEqual(result[0]["items"][0]["source_product_id"], result[1]["items"][0]["source_product_id"])

if __name__ == "__main__":
    unittest.main()

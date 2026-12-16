import sys
import unittest
from pathlib import Path
from uuid import UUID

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "server-tools/shared-inventory"))
from purchase_mapping_adapter import attach_purchase_mapping

A, B, C, OA, OB, OC = [str(UUID(int=i)) for i in range(1, 7)]
DAY = "2026-12-16"

def source(book, *items):
    return dict(book_id=book, day=DAY, status="SAVED_ROWS" if items else "NO_SAVED_ROWS",
                items=[dict(source_product_id=p, unit=u, name=n, remaining="2") for p,u,n in items])

def mapping(product="other-red", unit="件", target="red", revision=1):
    return dict(source_fruit_sync_id=product, source_unit=unit,
                target_fruit_sync_id=target, revision=revision)

class PurchaseMappingAdapterTest(unittest.TestCase):
    def run_mapping(self, sources, rows=(), scope=(A,B), owners=None):
        self.calls = []
        def read(sql, params):
            self.calls.append((sql,params))
            return rows
        return attach_purchase_mapping(A, OA, DAY, sources,
                owners if owners is not None else {A:OA,B:OB,C:OC}, scope, {"red"}, read)

    def test_existing_mapping_for_different_names_and_exact_units(self):
        rows=self.run_mapping([source(A,("red","件","红提")),
                              source(B,("other-red","件","葡萄"),("other-red","斤","葡萄"))],
                              [mapping()])
        self.assertEqual(rows[0]["items"][0]["mapped_product_id"], "red")
        self.assertEqual([i["mapped_product_id"] for i in rows[1]["items"]], ["red",None])
        self.assertEqual(len(self.calls),1)
        sql,params=self.calls[0]
        self.assertIn("purchase_collab_product_mapping_v84",sql)
        self.assertEqual(params,dict(viewer_book=A,viewer_owner=OA,source_book=B,source_owner=OB))

    def test_unmapped_retired_and_null_are_never_guessed(self):
        for entries in ([],[mapping(target="retired")],[mapping(target=None)]):
            result=self.run_mapping([source(A),source(B,("other-red","件","红提"))],entries)
            self.assertIsNone(result[1]["items"][0]["mapped_product_id"])

    def test_same_book_aliases_stay_separate(self):
        result=self.run_mapping([source(A),source(B,("other-red","件","葡萄"),("alias","件","红提"))],
                                [mapping(),mapping(product="alias")])
        self.assertEqual([i["mapped_product_id"] for i in result[1]["items"]],[None,None])

    def test_invalid_scope_owner_and_missing_source_status(self):
        for sources,scope,owners in (
            ([source(A),source(C)],(A,B),None),
            ([source(A)],(A,B),None),
            ([source(A),source(B)],(A,B),{A:OB,B:OB}),
            ([source(A),source(B),source(B)],(A,B),None)):
            with self.assertRaises(ValueError):
                self.run_mapping(sources,scope=scope,owners=owners)

    def test_conflicting_or_invalid_mapping_fails_closed(self):
        for entries in ([mapping(),mapping()],[mapping(revision=0)]):
            with self.assertRaisesRegex(ValueError,"AMBIGUOUS_MAPPING"):
                self.run_mapping([source(A),source(B,("other-red","件","红提"))],entries)

if __name__ == "__main__":
    unittest.main()

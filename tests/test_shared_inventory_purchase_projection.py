import sys
import unittest
from dataclasses import replace
from pathlib import Path
from uuid import UUID
sys.path.insert(0,str(Path(__file__).resolve().parents[1]/'server-tools/shared-inventory'))
from purchase_projection import Order, Line, Receipt, project_purchases

A,B,C,OA,OB,OC = [str(UUID(int=i)) for i in range(1,7)]
DAY='2026-12-16'
OWNERS={A:OA,B:OB}
L=Line('line','fruit','红提','件','3.50')
O=Order(B,'original',DAY,False,True,(L,))
M=Order(A,'shared-import-v84-mirror',DAY,False,False,(L,))
R=Receipt(A,M.sync_id,OA,B,O.sync_id,OB,DAY)

class PurchaseProjectionTest(unittest.TestCase):
    def test_original_and_mirror_count_once(self):
        p=project_purchases(DAY,OWNERS,[O,M],[R])
        self.assertTrue(p['complete'])
        self.assertEqual(len(p['lines']),1)
        self.assertEqual(p['lines'][0]['quantity'],'3.5')
        self.assertEqual(p['lines'][0]['source_book_id'],B)
        self.assertNotIn('cost',p['lines'][0])

    def test_deleted_original_and_mirror_not_counted(self):
        p=project_purchases(DAY,OWNERS,[replace(O,deleted=True),replace(M,deleted=True)],[R])
        self.assertTrue(p['complete'])
        self.assertEqual(p['lines'],[])
        p=project_purchases(DAY,OWNERS,[replace(O,deleted=True),M],[R])
        self.assertFalse(p['complete'])
        self.assertEqual(p['lines'],[])

    def test_unknown_mirror_receipt_or_owner_scope(self):
        for receipts in ([],[replace(R,source_owner=OC)],[replace(R,target_owner=OC)]):
            p=project_purchases(DAY,OWNERS,[O,M],receipts)
            self.assertFalse(p['source_coverage'][A])
            self.assertEqual(len(p['lines']),1)
        p=project_purchases(DAY,{A:OA},[M],[R])
        self.assertFalse(p['complete'])
        self.assertNotIn(B,str(p))

    def test_unverified_and_invalid_order_atomic_exclusion(self):
        for order in (replace(O,verified=False),replace(O,lines=(L,L)),
                      replace(O,lines=(L,replace(L,sync_id='bad',quantity='-1'))),
                      replace(O,lines=())):
            p=project_purchases(DAY,OWNERS,[order],[])
            self.assertFalse(p['complete'])
            self.assertEqual(p['lines'],[])

    def test_scope_and_duplicates_fail_closed(self):
        for orders,receipts in (([O,O],[]),([replace(O,book=C)],[]),
                                ([replace(O,day='2026-12-15')],[]),([O],[R,R]),
                                ([O],[replace(R,target_book=C)])):
            with self.assertRaises(ValueError):
                project_purchases(DAY,OWNERS,orders,receipts)

    def test_same_line_id_across_books_and_distinct_units(self):
        p=project_purchases(DAY,OWNERS,[O,replace(O,book=A,lines=(replace(L,unit='斤'),))],[])
        self.assertTrue(p['complete'])
        self.assertEqual({(i['source_book_id'],i['unit']) for i in p['lines']},{(A,'斤'),(B,'件')})

    def test_total_placeholder_is_not_inventory(self):
        p=project_purchases(DAY,OWNERS,[replace(O,lines=(replace(L,name='总价',quantity='0'),))],[])
        self.assertTrue(p['complete'])
        self.assertEqual(p['lines'],[])

if __name__=='__main__':
    unittest.main()

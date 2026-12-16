import sys
import unittest
from pathlib import Path
from types import SimpleNamespace
sys.path.insert(0,str(Path(__file__).resolve().parents[1]/'server-tools/shared-inventory'))
from prior_import_policy import select_reference_day, summarize_reference

A,B,C,D='a','b','c','d'
TODAY='2026-12-17'
DAY='2026-12-16'

def grant(book, starts='2026-12-14'):
    return SimpleNamespace(source_book_id=book,starts_on=starts)

def item(product='red', unit='件', remaining='0'):
    return dict(source_product_id=product,unit=unit,remaining=remaining)

def stock(book, *items, day=DAY, status=None):
    return dict(book_id=book,day=day,status=status or ('SAVED_ROWS' if items else 'NO_SAVED_ROWS'),items=list(items))

class PriorImportTest(unittest.TestCase):
    def test_latest_shared_day_not_newer_personal_only_date(self):
        self.assertEqual(select_reference_day(TODAY,A,[grant(B),grant(C)],
            {A:DAY,B:'2026-12-15',C:'2026-12-14'}),'2026-12-15')
        self.assertIsNone(select_reference_day(TODAY,A,[grant(B)],{A:DAY,B:None}))

    def test_never_pregrant_today_or_foreign(self):
        for dates in ({B:'2026-12-13'},{B:TODAY},{D:DAY}):
            with self.assertRaises(ValueError):
                select_reference_day(TODAY,A,[grant(B)],dates)
        self.assertIsNone(select_reference_day(TODAY,A,[grant(B,TODAY)],{B:None}))

    def test_mapped_merge_and_counted_zero(self):
        result=summarize_reference(A,DAY,[stock(A,item()),stock(B,item('grape',remaining='2.5'))],
            {(A,'red','件'):'red',(B,'grape','件'):'red'},{A,B})
        self.assertEqual(result['products'][0]['known_remaining'],'2.5')
        self.assertTrue(result['complete'])
        result=summarize_reference(A,DAY,[stock(A,item()),stock(B,item('grape'))],
            {(A,'red','件'):'red',(B,'grape','件'):'red'},{A,B})
        self.assertEqual(result['products'][0]['known_remaining'],'0')

    def test_unknown_and_unmapped_not_zero_or_complete(self):
        result=summarize_reference(A,DAY,[stock(A,item()),stock(B,item('grape',remaining='3'),item('unknown'))],
            {(A,'red','件'):'red',(B,'grape','件'):'red',(B,'unknown','件'):None},{A,B,C})
        self.assertFalse(result['complete'])
        self.assertEqual(result['counted_sources'],[A,B])
        self.assertEqual(result['skipped_unmapped'],1)
        self.assertEqual(result['products'][0]['counted_books'],[A,B])
        self.assertEqual(result['products'][0]['known_remaining'],'3')

    def test_missing_shared_source_never_falls_back_to_personal(self):
        result=summarize_reference(A,DAY,[stock(A,item(remaining='8')),stock(B,status='UNAVAILABLE')],
            {(A,'red','件'):'red'},{A,B})
        self.assertEqual(result['products'],[])
        self.assertFalse(result['complete'])

    def test_units_and_scope_and_duplicate(self):
        result=summarize_reference(A,DAY,[stock(A,item()),stock(B,item('grape','斤','3'))],
            {(A,'red','件'):'red',(B,'grape','斤'):'red'},{A,B})
        self.assertEqual({p['unit'] for p in result['products']},{'件','斤'})
        for sources in ([stock(B,item(),day='2026-12-15')],[stock(D,item())],
                        [stock(B,item(),item())]):
            with self.assertRaises(ValueError):
                summarize_reference(A,DAY,sources,{(B,'red','件'):'red'},{A,B})

if __name__=='__main__':
    unittest.main()

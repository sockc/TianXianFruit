import sys
import unittest
from pathlib import Path
sys.path.insert(0,str(Path(__file__).resolve().parents[1]/'server-tools/shared-inventory'))
from inventory_coverage import observed_coverage


def item(p='red', u='件', q='0'):
    return dict(source_product_id=p,unit=u,remaining=q,counted=True)


def stock(*items, book='a', status='SAVED_ROWS'):
    return dict(book_id=book,status=status,items=list(items))


def purchase(*items, complete=True):
    return dict(lines=[dict(i,source_book_id='a') for i in items],source_coverage={'a':complete})


class CoverageTest(unittest.TestCase):
    def test_purchase_only_is_missing_not_zero(self):
        r=observed_coverage([stock()],purchase(item()),[],{'a':True})[0]
        self.assertEqual(r['missing'],[dict(source_product_id='red',unit='件')])
        self.assertFalse(r['observed_complete'])

    def test_saved_zero_counts(self):
        r=observed_coverage([stock(item())],purchase(item()),[],{'a':True})[0]
        self.assertTrue(r['observed_complete'])

    def test_positive_prior_stock_only(self):
        prior=[dict(item('old',q='2'),book_id='a'),dict(item('empty'),book_id='a')]
        r=observed_coverage([stock()],purchase(),prior,{'a':True})[0]
        self.assertEqual(r['missing'],[dict(source_product_id='old',unit='件')])

    def test_unknown_prior_or_purchases_never_complete(self):
        for prior,complete in [(False,True),(True,False)]:
            r=observed_coverage([stock(item())],purchase(item(),complete=complete),[],{'a':prior})[0]
            self.assertFalse(r['observed_complete'])

    def test_units_are_separate(self):
        r=observed_coverage([stock(item(u='斤'))],purchase(item()),[],{'a':True})[0]
        self.assertEqual(r['missing'][0]['unit'],'件')

    def test_foreign_data_and_bad_prior_quantity(self):
        for prior in ([dict(item(q='2'),book_id='b')],[dict(item(q='NaN'),book_id='a')]):
            with self.assertRaises(ValueError):
                observed_coverage([stock()],purchase(),prior,{'a':True})

if __name__=='__main__':
    unittest.main()

"""Observed inventory coverage, not a claim of physical stock completeness."""
from decimal import Decimal, InvalidOperation


def observed_coverage(stock, purchases, previous, prior_available):
    """Use source IDs + units, never names; do not turn missing rows into zero.

    previous contains saved rows from the previous operating day for each
    authorized source. A reader must establish prior_available independently.
    An empty prior snapshot is not proof that all prior stock was counted.
    """
    books = {s['book_id'] for s in stock}
    if len(books) != len(stock) or set(prior_available) != books:
        raise ValueError('COVERAGE_SCOPE')
    expected = {b: set() for b in books}
    observed = {b: set() for b in books}
    def key(i):
        return (i['source_product_id'], i['unit'])
    for s in stock:
        b = s['book_id']
        for i in s['items']:
            if i.get('counted') is True:
                observed[b].add(key(i))
    for p in purchases['lines']:
        b = p['source_book_id']
        if b not in books:
            raise ValueError('COVERAGE_SCOPE')
        expected[b].add(key(p))
    for p in previous:
        b = p['book_id']
        if b not in books:
            raise ValueError('COVERAGE_SCOPE')
        try:
            n = Decimal(str(p['remaining']))
            if not n.is_finite() or n < 0:
                raise ValueError('INVALID_PRIOR_QUANTITY')
        except InvalidOperation as exc:
            raise ValueError('INVALID_PRIOR_QUANTITY') from exc
        if n > 0:
            expected[b].add(key(p))
    result = []
    for s in stock:
        b = s['book_id']
        missing = expected[b] - observed[b]
        known = (s['status'] != 'UNAVAILABLE' and prior_available[b] is True
                 and purchases['source_coverage'].get(b) is True)
        result.append(dict(book_id=b, expected_count=len(expected[b]),
                           counted_count=len(observed[b]),
                           missing=[dict(source_product_id=p,unit=u) for p,u in sorted(missing)],
                           coverage_known=known, observed_complete=known and not missing))
    return result

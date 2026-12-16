"""Pure read-only reference selection and aggregation for purchase import."""
from collections import defaultdict
from decimal import Decimal
from reference_projection import day as valid_day


def select_reference_day(current_day, viewer, grants, latest_by_book):
    current_day = valid_day(current_day)
    eligible = {viewer: None, **{g.source_book_id: g.starts_on for g in grants}}
    if not set(latest_by_book).issubset(eligible):
        raise ValueError("IMPORT_SCOPE")
    dates = []
    for book, value in latest_by_book.items():
        if value is None:
            continue
        value = valid_day(value)
        if value >= current_day or (eligible[book] is not None and value < eligible[book]):
            raise ValueError("IMPORT_DATE_SCOPE")
        # Never let a newer personal-only date masquerade as shared inventory.
        if book != viewer:
            dates.append(value)
    return max(dates) if dates else None


def summarize_reference(viewer, day, stock, mapped, scope):
    totals = defaultdict(lambda: Decimal("0"))
    member_keys = defaultdict(set)
    skipped = 0
    available = set()
    for source in stock:
        book = source["book_id"]
        if book not in scope or source["day"] != day:
            raise ValueError("IMPORT_SCOPE")
        if source["status"] == "SAVED_ROWS":
            available.add(book)
        for item in source["items"]:
            key = (book, item["source_product_id"], item["unit"])
            target = mapped[key]
            if target is None:
                skipped += 1
                continue
            product_key = (target, item["unit"])
            if book in member_keys[product_key]:
                raise ValueError("IMPORT_DUPLICATE")
            member_keys[product_key].add(book)
            totals[product_key] += Decimal(item["remaining"])
    # Missing or invalid shared source counts must not silently import own stock.
    if not (available - {viewer}):
        totals.clear()
        member_keys.clear()
    products = [dict(mapped_product_id=p, unit=u, known_remaining=format(q, "f"),
                     counted_books=sorted(member_keys[p,u]),
                     complete=member_keys[p,u] == scope)
                for (p,u),q in sorted(totals.items())]
    return dict(book_id=viewer, reference_day=day, products=products,
                source_books=sorted(scope), counted_sources=sorted(available),
                skipped_unmapped=skipped, complete=available == scope and skipped == 0
                and all(p["complete"] for p in products), schema_version=1)



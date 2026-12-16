"""RC3C: quantity-only purchase projection; no writes.

The production adapter supplies already scoped formal orders and their verified
whole-order lines. V84 import receipts identify mirrors; pending purchase plans
are never inputs. All IDs are source-book scoped.
"""
from dataclasses import dataclass
from reference_projection import book_id, day, identifier, label, quantity

MIRROR_PREFIX = "shared-import-v84-"

@dataclass(frozen=True)
class Order:
    book: str
    sync_id: str
    day: str
    deleted: bool
    verified: bool
    lines: tuple

@dataclass(frozen=True)
class Line:
    sync_id: str
    source_product_id: str
    name: str
    unit: str
    quantity: str

@dataclass(frozen=True)
class Receipt:
    target_book: str
    target_order: str
    target_owner: str
    source_book: str
    source_order: str
    source_owner: str
    day: str

def project_purchases(requested_day, owners, orders, receipts):
    requested_day = day(requested_day)
    owners = {book_id(b): book_id(u) for b,u in owners.items()}
    complete = {b: True for b in owners}
    originals, mirrors = {}, {}
    seen = set()
    for order in orders:
        b, sid = book_id(order.book), identifier(order.sync_id)
        key = (b,sid)
        if b not in owners or order.day != requested_day or key in seen:
            raise ValueError("ORDER_SCOPE_OR_DUPLICATE")
        seen.add(key)
        if order.deleted:
            continue
        if sid.startswith(MIRROR_PREFIX):
            mirrors[key] = order
        elif order.verified:
            originals[key] = order
        else:
            complete[b] = False
    links = {}
    for receipt in receipts:
        b, sid = book_id(receipt.target_book), identifier(receipt.target_order)
        if b not in owners or receipt.day != requested_day or (b,sid) in links:
            raise ValueError("RECEIPT_SCOPE_OR_DUPLICATE")
        links[b,sid] = receipt
    # A mirror never contributes quantity, even if the source is inaccessible.
    # Mark coverage incomplete rather than guessing or leaking an external book.
    for (b,sid) in mirrors:
        r = links.get((b,sid))
        if (r is None or r.target_owner != owners[b] or
                owners.get(r.source_book) != r.source_owner or
                (r.source_book,r.source_order) not in originals):
            complete[b] = False
    lines = []
    for (b,sid),order in sorted(originals.items()):
        staged, line_ids = [], set()
        try:
            if not order.lines:
                raise ValueError("EMPTY_ORDER")
            for line in order.lines:
                lid = identifier(line.sync_id)
                if lid in line_ids or lid.startswith(MIRROR_PREFIX):
                    raise ValueError("LINE_IDENTITY")
                line_ids.add(lid)
                name = label(line.name,160)
                if name == "总价":
                    continue
                unit = label(line.unit,20)
                if line.unit != unit:
                    raise ValueError("UNIT")
                qty = quantity(line.quantity)
                if qty == "0":
                    raise ValueError("ZERO_QUANTITY")
                staged.append(dict(source_book_id=b, order_id=sid, item_id=lid,
                    source_product_id=identifier(line.source_product_id), name=name,
                    unit=unit, quantity=qty))
        except (ValueError,TypeError,AttributeError):
            complete[b] = False
            continue
        lines.extend(staged)
    return dict(lines=lines, source_coverage=complete,
                complete=all(complete.values()))

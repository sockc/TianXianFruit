"""Exercise isolated SQLite transaction semantics; not a production DB adapter."""
import sqlite3
import tempfile
import unittest
from pathlib import Path

SCHEMA = (Path(__file__).resolve().parents[1] / "prototype/purchase_journal.sql").read_text()

class JournalTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.path = str(Path(self.tmp.name) / "isolated.sqlite")
        self.db = sqlite3.connect(self.path)
        self.db.executescript(SCHEMA)

    def tearDown(self):
        self.db.close()
        self.tmp.cleanup()

    def enqueue(self, book, op, order, body):
        # A single SQLite transaction: either both rows commit, or neither.
        with self.db:
            self.db.execute("INSERT INTO purchase_projection VALUES('a',?,?,?,0)", (book, order, body))
            self.db.execute("""INSERT INTO purchase_journal
                (account,book_id,operation_id,order_sync_id,action,next_body,state)
                VALUES('a',?,?,?,'CREATE',?,'QUEUED')""", (book, op, order, body))

    def state(self, book, op):
        return self.db.execute("SELECT state FROM purchase_journal WHERE account='a' AND book_id=? AND operation_id=?", (book,op)).fetchone()[0]

    def reserve(self, book, op, request):
        with self.db:
            return self.db.execute("""UPDATE purchase_journal SET state='RESERVED',exact_request=?
              WHERE account='a' AND book_id=? AND operation_id=? AND state='QUEUED'""",
              (request,book,op)).rowcount

    def test_atomic_rollback_when_journal_insert_fails(self):
        self.enqueue("b","op","order","first")
        with self.assertRaises(sqlite3.IntegrityError):
            self.enqueue("b","op","second","second")
        self.assertIsNone(self.db.execute("SELECT body FROM purchase_projection WHERE order_sync_id='second'").fetchone())

    def test_restart_preserves_independent_orders_and_scope(self):
        self.enqueue("b","op","order","first")
        self.enqueue("b","op2","order2","second")
        self.enqueue("other","op","order","third")
        self.assertEqual(1,self.reserve("b","op",b"original"))
        self.db.close()
        self.db = sqlite3.connect(self.path)
        self.assertEqual("RESERVED",self.state("b","op"))
        self.assertEqual("QUEUED",self.state("b","op2"))
        self.assertEqual("QUEUED",self.state("other","op"))
        self.assertEqual(0,self.reserve("b","op",b"replacement"))
        self.assertEqual(b"original",self.db.execute("SELECT exact_request FROM purchase_journal WHERE book_id='b' AND operation_id='op'").fetchone()[0])

    def test_rejected_or_unknown_does_not_release_original(self):
        self.enqueue("b","op","order","first")
        self.reserve("b","op",b"original")
        with self.db:
            self.db.execute("UPDATE purchase_journal SET state='UNKNOWN' WHERE book_id='b' AND operation_id='op'")
        for sql in [
            "UPDATE purchase_journal SET exact_request=X'00' WHERE operation_id='op'",
            "UPDATE purchase_journal SET state='QUEUED' WHERE operation_id='op'",
            "UPDATE purchase_journal SET state='CANCELLED' WHERE operation_id='op'",
            "UPDATE purchase_journal SET next_body='changed' WHERE operation_id='op'",
            "UPDATE purchase_journal SET state='CONFIRMED' WHERE operation_id='op'"
        ]:
            with self.assertRaises(sqlite3.IntegrityError):
                with self.db: self.db.execute(sql)
        with self.db:
            self.db.execute("UPDATE purchase_journal SET state='REJECTED' WHERE operation_id='op'")
        self.assertEqual("REJECTED",self.state("b","op"))
        self.assertEqual("first",self.db.execute("SELECT body FROM purchase_projection").fetchone()[0])

    def test_receipt_and_readback_are_separate_transitions(self):
        self.enqueue("b","op","order","first")
        self.reserve("b","op",b"original")
        with self.assertRaises(sqlite3.IntegrityError):
            with self.db: self.db.execute("UPDATE purchase_journal SET state='ACCEPTED' WHERE operation_id='op'")
        with self.db:
            self.db.execute("UPDATE purchase_journal SET state='ACCEPTED',receipt=X'01' WHERE operation_id='op'")
        self.assertEqual("ACCEPTED",self.state("b","op"))
        with self.db:
            self.db.execute("UPDATE purchase_journal SET state='CONFIRMED' WHERE operation_id='op'")
        self.assertEqual("CONFIRMED",self.state("b","op"))

    def test_edit_and_delete_projection_and_intent_rollback(self):
        self.enqueue("b","op","order","old")
        self.reserve("b","op",b"request")
        with self.db:
            self.db.execute("UPDATE purchase_journal SET state='ACCEPTED',receipt=X'01' WHERE operation_id='op'")
            self.db.execute("UPDATE purchase_journal SET state='CONFIRMED' WHERE operation_id='op'")
        with self.db:
            self.db.execute("UPDATE purchase_projection SET body='new' WHERE book_id='b' AND order_sync_id='order'")
            self.db.execute("""INSERT INTO purchase_journal
                (account,book_id,operation_id,order_sync_id,action,expected_version,previous_body,next_body,state)
                VALUES('a','b','edit','order','EDIT',7,'old','new','QUEUED')""")
        with self.assertRaises(sqlite3.IntegrityError):
            with self.db:
                self.db.execute("UPDATE purchase_projection SET deleted=1 WHERE book_id='b' AND order_sync_id='order'")
                self.db.execute("""INSERT INTO purchase_journal
                    (account,book_id,operation_id,order_sync_id,action,expected_version,previous_body,state)
                    VALUES('a','b','delete','order','DELETE',8,'new','QUEUED')""")
        self.assertEqual(("new",0),self.db.execute("SELECT body,deleted FROM purchase_projection").fetchone())

-- Isolated proof of concept. Never run against an existing ledger database.
PRAGMA foreign_keys=ON;
CREATE TABLE purchase_projection (
  account TEXT NOT NULL, book_id TEXT NOT NULL, order_sync_id TEXT NOT NULL,
  body TEXT NOT NULL, deleted INTEGER NOT NULL CHECK(deleted IN (0,1)),
  PRIMARY KEY(account,book_id,order_sync_id)
);
CREATE TABLE purchase_journal (
  account TEXT NOT NULL, book_id TEXT NOT NULL, operation_id TEXT NOT NULL,
  order_sync_id TEXT NOT NULL, action TEXT NOT NULL CHECK(action IN ('CREATE','EDIT','DELETE')),
  expected_version INTEGER, previous_body TEXT, next_body TEXT,
  state TEXT NOT NULL CHECK(state IN ('QUEUED','RESERVED','UNKNOWN','ACCEPTED','CONFIRMED','REJECTED','CANCELLED')),
  exact_request BLOB, receipt BLOB,
  PRIMARY KEY(account,book_id,operation_id),
  FOREIGN KEY(account,book_id,order_sync_id) REFERENCES purchase_projection(account,book_id,order_sync_id),
  CHECK((action='CREATE' AND expected_version IS NULL AND previous_body IS NULL AND next_body IS NOT NULL)
     OR (action='EDIT' AND expected_version IS NOT NULL AND expected_version>0 AND previous_body IS NOT NULL AND next_body IS NOT NULL)
     OR (action='DELETE' AND expected_version IS NOT NULL AND expected_version>0 AND previous_body IS NOT NULL AND next_body IS NULL)),
  CHECK(state IN ('QUEUED','CANCELLED') OR exact_request IS NOT NULL),
  CHECK(state NOT IN ('ACCEPTED','CONFIRMED') OR receipt IS NOT NULL)
);
-- Rejected requests retain the draft and block replacing it with an unrelated intent.
CREATE UNIQUE INDEX one_unresolved_purchase ON purchase_journal(account,book_id,order_sync_id)
WHERE state NOT IN ('CONFIRMED','CANCELLED');
CREATE TRIGGER immutable_purchase_request BEFORE UPDATE ON purchase_journal
WHEN OLD.exact_request IS NOT NULL AND NEW.exact_request IS NOT OLD.exact_request
BEGIN SELECT RAISE(ABORT,'original request must not change'); END;
CREATE TRIGGER immutable_purchase_intent BEFORE UPDATE ON purchase_journal
WHEN NEW.account IS NOT OLD.account OR NEW.book_id IS NOT OLD.book_id
  OR NEW.operation_id IS NOT OLD.operation_id OR NEW.order_sync_id IS NOT OLD.order_sync_id
  OR NEW.action IS NOT OLD.action OR NEW.expected_version IS NOT OLD.expected_version
  OR NEW.previous_body IS NOT OLD.previous_body OR NEW.next_body IS NOT OLD.next_body
BEGIN SELECT RAISE(ABORT,'original intent must not change'); END;
CREATE TRIGGER guarded_purchase_state BEFORE UPDATE OF state ON purchase_journal
WHEN NEW.state<>OLD.state AND NOT (
 (OLD.state='QUEUED' AND NEW.state IN ('RESERVED','CANCELLED')) OR
 (OLD.state='RESERVED' AND NEW.state IN ('UNKNOWN','ACCEPTED','REJECTED')) OR
 (OLD.state='UNKNOWN' AND NEW.state IN ('ACCEPTED','REJECTED')) OR
 (OLD.state='ACCEPTED' AND NEW.state='CONFIRMED'))
BEGIN SELECT RAISE(ABORT,'invalid journal transition'); END;

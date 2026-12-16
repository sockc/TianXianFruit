-- RC3B candidate only: additive, never executed by the legacy migration path.
CREATE TABLE IF NOT EXISTS shared_inventory_grant_rc3 (
    source_book_id uuid NOT NULL REFERENCES books(id) ON DELETE CASCADE,
    recipient_book_id uuid NOT NULL REFERENCES books(id) ON DELETE CASCADE,
    source_owner_id uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    recipient_owner_id uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    state varchar(12) NOT NULL CHECK (state IN ('PENDING','ACTIVE','REVOKED','REJECTED')),
    revision bigint NOT NULL CHECK (revision > 0),
    accepted_day date,
    updated_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (source_book_id, recipient_book_id),
    CHECK (source_book_id <> recipient_book_id),
    CHECK (source_owner_id <> recipient_owner_id),
    CHECK ((state = 'ACTIVE') = (accepted_day IS NOT NULL))
);
CREATE INDEX IF NOT EXISTS shared_inventory_grant_rc3_recipient_idx
    ON shared_inventory_grant_rc3(recipient_book_id, recipient_owner_id);

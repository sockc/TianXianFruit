-- Additive candidate, not applied. Existing native grants and history are unchanged.
-- New invitations carry explicit sender edit consent bound to that INVITED revision.
CREATE TABLE public.business_share_bilateral_offer_rc14 (
    source_book_id uuid NOT NULL,
    recipient_book_id uuid NOT NULL,
    source_owner_id uuid NOT NULL REFERENCES public.users(id),
    recipient_owner_id uuid NOT NULL REFERENCES public.users(id),
    invite_revision bigint NOT NULL CHECK(invite_revision>0),
    sender_allow_edit boolean NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    valid_until timestamptz NOT NULL,
    PRIMARY KEY(source_book_id,recipient_book_id,invite_revision),
    FOREIGN KEY(source_book_id,recipient_book_id)
        REFERENCES public.business_share_reset_rc1(source_book_id,recipient_book_id),
    CHECK(source_book_id<>recipient_book_id AND source_owner_id<>recipient_owner_id),
    CHECK(valid_until=created_at+interval '365 days')
);

-- Old ACTIVE grants have no term row and are not modified. New ACTIVE revisions
-- carry a fixed lifetime. EVERY native read/edit/reference/replay path must
-- enforce this term (and the owner master switches) before advertising RC14.
CREATE TABLE public.business_share_bilateral_term_rc14 (
    source_book_id uuid NOT NULL,
    recipient_book_id uuid NOT NULL,
    grant_revision bigint NOT NULL CHECK(grant_revision>0),
    accepted_at timestamptz NOT NULL,
    expires_at timestamptz NOT NULL,
    PRIMARY KEY(source_book_id,recipient_book_id,grant_revision),
    FOREIGN KEY(source_book_id,recipient_book_id)
        REFERENCES public.business_share_reset_rc1(source_book_id,recipient_book_id),
    CHECK(expires_at=accepted_at+interval '365 days')
);

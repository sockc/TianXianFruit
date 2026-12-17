-- Candidate only: apply after exact live schema and isolated PG acceptance.
-- No existing row or grant is modified; no finance tables are referenced.
CREATE TABLE public.shared_management_setting_rc13 (
    book_id uuid PRIMARY KEY REFERENCES public.books(id),
    owner_user_id uuid NOT NULL REFERENCES public.users(id),
    purchase_enabled boolean NOT NULL,
    inventory_view boolean NOT NULL,
    business_enabled boolean NOT NULL,
    revision bigint NOT NULL CHECK (revision > 0),
    purchase_resumed_on date,
    inventory_resumed_on date,
    business_resumed_on date,
    updated_at timestamptz NOT NULL DEFAULT now()
);

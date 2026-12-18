-- Candidate, apply only after complete coverage and real isolated PG acceptance.
-- No finance or existing native grant row is updated.
CREATE TABLE public.business_share_native_activation_rc15 (
    singleton boolean PRIMARY KEY CHECK(singleton),
    activated boolean NOT NULL DEFAULT false,
    activated_at timestamptz,
    CHECK (activated = (activated_at IS NOT NULL))
);
INSERT INTO public.business_share_native_activation_rc15(singleton,activated)
VALUES (true,false);
-- Deliberately no activation UPDATE in this package. A future verifier must
-- prove coverage before activating. Never reset the latch to fall back to RC1.

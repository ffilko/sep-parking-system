CREATE TABLE outbox_events (
    id uuid PRIMARY KEY,
    payment_id uuid NOT NULL REFERENCES crypto_payments(id),
    event_type varchar(64) NOT NULL CHECK (btrim(event_type) <> ''),
    payload jsonb NOT NULL CHECK (jsonb_typeof(payload) = 'object'),
    retry_count integer NOT NULL DEFAULT 0 CHECK (retry_count >= 0),
    next_attempt_at timestamptz NOT NULL,
    created_at timestamptz NOT NULL,
    processed_at timestamptz
);

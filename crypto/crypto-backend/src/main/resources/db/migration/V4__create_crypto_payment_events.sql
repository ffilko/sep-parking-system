CREATE TABLE crypto_payment_events (
    id uuid PRIMARY KEY,
    payment_id uuid NOT NULL REFERENCES crypto_payments(id),
    event_type varchar(64) NOT NULL CHECK (btrim(event_type) <> ''),
    previous_status varchar(32) CHECK (previous_status IN (
        'WAITING_FOR_PAYMENT', 'SUBMITTED', 'CONFIRMING', 'SUCCESS',
        'FAILED', 'EXPIRED', 'CANCELLED', 'MANUAL_REVIEW'
    )),
    new_status varchar(32) NOT NULL CHECK (new_status IN (
        'WAITING_FOR_PAYMENT', 'SUBMITTED', 'CONFIRMING', 'SUCCESS',
        'FAILED', 'EXPIRED', 'CANCELLED', 'MANUAL_REVIEW'
    )),
    reason varchar(500),
    created_at timestamptz NOT NULL
);

-- The V2 partial unique index excludes past attempts.
CREATE INDEX crypto_payments_psp_history
    ON crypto_payments (psp_transaction_id, created_at DESC, id DESC);

CREATE INDEX crypto_payments_merchant ON crypto_payments (merchant_id);
CREATE INDEX crypto_payments_expiry ON crypto_payments (status, expires_at, id);

CREATE INDEX crypto_transactions_payment ON crypto_transactions (payment_id, detected_at, id);
CREATE INDEX crypto_transactions_status ON crypto_transactions (status, detected_at, id);

CREATE INDEX crypto_payment_events_history ON crypto_payment_events (payment_id, created_at, id);

CREATE INDEX outbox_events_payment ON outbox_events (payment_id);
CREATE INDEX outbox_events_due ON outbox_events (next_attempt_at, id)
    WHERE processed_at IS NULL;

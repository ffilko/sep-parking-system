-- A payment is refunded at most once and always in full.
ALTER TABLE payment_results ADD COLUMN refunded_at timestamptz
    CHECK (refunded_at IS NULL OR result = 'SUCCESS');

ALTER TABLE crypto_transactions ADD COLUMN check_after timestamptz NOT NULL DEFAULT now();
CREATE INDEX crypto_transactions_due ON crypto_transactions(check_after, id)
    WHERE status IN ('PENDING','CONFIRMING');

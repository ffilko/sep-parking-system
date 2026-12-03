ALTER TABLE acquirer_payments ALTER COLUMN qr_content DROP NOT NULL;

ALTER TABLE qr_payment_results
    ALTER COLUMN account_id DROP NOT NULL,
    ADD CHECK (result = 'FAILED' OR account_id IS NOT NULL);

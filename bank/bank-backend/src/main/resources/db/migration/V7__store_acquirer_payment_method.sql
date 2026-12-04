ALTER TABLE acquirer_payments ADD COLUMN payment_method varchar(4);

UPDATE acquirer_payments
SET payment_method = CASE WHEN qr_content IS NULL THEN 'CARD' ELSE 'QR' END;

ALTER TABLE acquirer_payments
    ALTER COLUMN payment_method SET NOT NULL,
    ADD CONSTRAINT acquirer_payment_method_content_check CHECK (
        (payment_method = 'QR' AND qr_content IS NOT NULL)
        OR (payment_method = 'CARD' AND qr_content IS NULL)
    );

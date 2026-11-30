ALTER TABLE acquirer_payments
    ADD COLUMN amount_rsd numeric(14, 2),
    ADD COLUMN exchange_rate numeric,
    ADD COLUMN exchange_source varchar(32),
    ADD COLUMN exchange_published_at timestamptz;

UPDATE acquirer_payments
SET amount_rsd = amount, exchange_rate = 1, exchange_source = 'RSD';

ALTER TABLE acquirer_payments
    ALTER COLUMN amount_rsd SET NOT NULL,
    ALTER COLUMN exchange_rate SET NOT NULL,
    ALTER COLUMN exchange_source SET NOT NULL,
    ADD CHECK (amount_rsd > 0),
    ADD CHECK (exchange_rate > 0);

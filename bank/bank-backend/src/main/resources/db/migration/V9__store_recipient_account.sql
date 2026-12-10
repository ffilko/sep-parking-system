ALTER TABLE acquirer_payments
    ADD COLUMN recipient_account VARCHAR(18)
        CHECK (recipient_account ~ '^[0-9]{18}$');

CREATE TABLE merchant_account_balances (
    account_number VARCHAR(18) PRIMARY KEY CHECK (account_number ~ '^[0-9]{18}$'),
    received_rsd NUMERIC NOT NULL CHECK (received_rsd >= 0)
);

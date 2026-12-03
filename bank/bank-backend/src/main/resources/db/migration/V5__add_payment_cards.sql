CREATE TABLE payment_cards (
    id uuid PRIMARY KEY,
    account_id uuid NOT NULL REFERENCES bank_accounts(id),
    pan_hmac char(64) NOT NULL UNIQUE,
    pan_last4 char(4) NOT NULL,
    expiry char(5) NOT NULL CHECK (expiry ~ '^(0[1-9]|1[0-2])/[0-9]{2}$')
);

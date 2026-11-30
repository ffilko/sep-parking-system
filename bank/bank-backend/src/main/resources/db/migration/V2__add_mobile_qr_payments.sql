CREATE TABLE bank_accounts (
    id uuid PRIMARY KEY,
    username varchar(80) NOT NULL UNIQUE,
    password_hash varchar(100) NOT NULL,
    available_rsd numeric(14,2) NOT NULL CHECK (available_rsd >= 0)
);

CREATE TABLE mobile_bank_sessions (
    token_hash char(64) PRIMARY KEY,
    account_id uuid NOT NULL REFERENCES bank_accounts(id),
    expires_at timestamptz NOT NULL
);

CREATE TABLE qr_payment_results (
    payment_id uuid PRIMARY KEY REFERENCES acquirer_payments(id),
    account_id uuid NOT NULL REFERENCES bank_accounts(id),
    global_transaction_id uuid NOT NULL UNIQUE,
    result varchar(7) NOT NULL CHECK (result IN ('SUCCESS', 'FAILED')),
    decided_at timestamptz NOT NULL,
    amount_rsd numeric(14,2) NOT NULL CHECK (amount_rsd > 0)
);

CREATE UNIQUE INDEX acquirer_qr_content_unique ON acquirer_payments (qr_content);

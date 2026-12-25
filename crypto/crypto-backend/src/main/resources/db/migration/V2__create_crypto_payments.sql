CREATE TABLE crypto_payments (
    id uuid PRIMARY KEY,
    merchant_id uuid NOT NULL REFERENCES crypto_merchants(id),
    psp_transaction_id uuid NOT NULL,
    attempt_id uuid NOT NULL UNIQUE,
    payment_reference uuid NOT NULL UNIQUE,
    checkout_token_hash varchar(64) NOT NULL UNIQUE CHECK (checkout_token_hash ~ '^[0-9a-f]{64}$'),
    fiat_amount numeric(19, 4) NOT NULL CHECK (fiat_amount > 0 AND fiat_amount <> 'NaN'),
    fiat_currency varchar(3) NOT NULL CHECK (fiat_currency ~ '^[A-Z]{3}$'),
    exchange_rate numeric(38, 18) NOT NULL CHECK (exchange_rate > 0 AND exchange_rate <> 'NaN'),
    exchange_source varchar(32) NOT NULL CHECK (btrim(exchange_source) <> ''),
    exchange_fetched_at timestamptz NOT NULL,
    expected_amount_wei numeric(78, 0) NOT NULL CHECK (expected_amount_wei > 0 AND expected_amount_wei <> 'NaN'),
    crypto_currency varchar(10) NOT NULL CHECK (crypto_currency = 'ETH'),
    recipient_address varchar(42) NOT NULL CHECK (
        recipient_address ~ '^0x[0-9a-fA-F]{40}$' AND recipient_address <> '0x0000000000000000000000000000000000000000'
    ),
    chain_id bigint NOT NULL CHECK (chain_id = 11155111),
    required_confirmations integer NOT NULL CHECK (required_confirmations > 0),
    status varchar(32) NOT NULL CHECK (status IN (
        'WAITING_FOR_PAYMENT', 'SUBMITTED', 'CONFIRMING', 'SUCCESS',
        'FAILED', 'EXPIRED', 'CANCELLED', 'MANUAL_REVIEW'
    )),
    created_at timestamptz NOT NULL,
    expires_at timestamptz NOT NULL CHECK (expires_at > created_at),
    confirmed_at timestamptz,
    version bigint NOT NULL DEFAULT 0,
    CHECK (status <> 'SUCCESS' OR confirmed_at IS NOT NULL)
);

-- Preserve previous attempts, but never start another while payment is unresolved or successful.
CREATE UNIQUE INDEX crypto_payments_one_open_or_paid
    ON crypto_payments (psp_transaction_id)
    WHERE status NOT IN ('EXPIRED', 'FAILED', 'CANCELLED');

CREATE TABLE crypto_transactions (
    id uuid PRIMARY KEY,
    payment_id uuid NOT NULL REFERENCES crypto_payments(id),
    transaction_hash varchar(66) NOT NULL CHECK (transaction_hash ~ '^0x[0-9a-f]{64}$'),
    chain_id bigint NOT NULL CHECK (chain_id = 11155111),
    sender_address varchar(42) CHECK (sender_address ~ '^0x[0-9a-fA-F]{40}$'),
    recipient_address varchar(42) CHECK (recipient_address ~ '^0x[0-9a-fA-F]{40}$'),
    received_amount_wei numeric(78, 0) CHECK (received_amount_wei >= 0 AND received_amount_wei <> 'NaN'),
    block_number bigint CHECK (block_number >= 0),
    block_hash varchar(66) CHECK (block_hash ~ '^0x[0-9a-fA-F]{64}$'),
    confirmations integer NOT NULL DEFAULT 0 CHECK (confirmations >= 0),
    status varchar(32) NOT NULL CHECK (status IN (
        'PENDING', 'CONFIRMING', 'CONFIRMED', 'FAILED', 'INVALID', 'REPLACED'
    )),
    detected_at timestamptz NOT NULL,
    block_timestamp timestamptz,
    confirmed_at timestamptz,
    UNIQUE (chain_id, transaction_hash),
    CHECK (status <> 'CONFIRMED' OR (
        sender_address IS NOT NULL AND recipient_address IS NOT NULL
        AND received_amount_wei IS NOT NULL AND block_number IS NOT NULL
        AND block_hash IS NOT NULL AND block_timestamp IS NOT NULL
        AND confirmations > 0 AND confirmed_at IS NOT NULL
    ))
);

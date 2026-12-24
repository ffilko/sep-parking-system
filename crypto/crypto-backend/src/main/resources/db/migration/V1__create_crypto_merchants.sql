CREATE TABLE crypto_merchants (
    id uuid PRIMARY KEY,
    merchant_id varchar(100) NOT NULL UNIQUE CHECK (btrim(merchant_id) <> ''),
    name varchar(150) NOT NULL CHECK (btrim(name) <> ''),
    wallet_address varchar(42) NOT NULL CHECK (
        wallet_address ~ '^0x[0-9a-fA-F]{40}$' AND wallet_address <> '0x0000000000000000000000000000000000000000'
    ),
    chain_id bigint NOT NULL CHECK (chain_id = 11155111),
    active boolean NOT NULL DEFAULT true,
    created_at timestamptz NOT NULL
);

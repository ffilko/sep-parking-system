CREATE TABLE qr_reference_counters (
    terminal_id varchar(8) NOT NULL,
    reference_date date NOT NULL,
    last_number integer NOT NULL,
    PRIMARY KEY (terminal_id, reference_date)
);

CREATE TABLE acquirer_payments (
    id uuid PRIMARY KEY,
    psp_transaction_id uuid NOT NULL UNIQUE,
    merchant_id varchar(100) NOT NULL,
    stan varchar(6) NOT NULL,
    psp_timestamp timestamptz NOT NULL,
    amount numeric(14, 2) NOT NULL CHECK (amount > 0),
    currency varchar(3) NOT NULL,
    expires_at timestamptz NOT NULL,
    qr_content text NOT NULL,
    UNIQUE (merchant_id, stan, psp_timestamp)
);

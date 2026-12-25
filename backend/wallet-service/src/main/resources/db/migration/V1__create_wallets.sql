CREATE TABLE wallets (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL,
    wallet_number VARCHAR(12) NOT NULL,
    wallet_type VARCHAR(16) NOT NULL,
    balance NUMERIC(19, 2) NOT NULL DEFAULT 0.00,
    currency VARCHAR(3) NOT NULL DEFAULT 'TRY',
    status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE',
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT wallets_user_id_unique UNIQUE (user_id),
    CONSTRAINT wallets_number_unique UNIQUE (wallet_number),
    CONSTRAINT wallets_number_format CHECK (wallet_number ~ '^[0-9]{12}$'),
    CONSTRAINT wallets_type_valid CHECK (wallet_type IN ('CUSTOMER', 'MERCHANT')),
    CONSTRAINT wallets_balance_valid CHECK (balance >= 0 AND balance <> 'NaN'::numeric),
    CONSTRAINT wallets_customer_balance_limit CHECK (wallet_type <> 'CUSTOMER' OR balance <= 250000.00),
    CONSTRAINT wallets_currency_valid CHECK (currency = 'TRY'),
    CONSTRAINT wallets_status_valid CHECK (status IN ('ACTIVE', 'FROZEN', 'CLOSED'))
);

CREATE TABLE payments (
    id UUID PRIMARY KEY,
    customer_id UUID NOT NULL,
    merchant_id UUID NOT NULL REFERENCES merchants (id),
    -- Check precision before any rounding to whole kurus.
    amount NUMERIC NOT NULL,
    currency CHAR(3) NOT NULL CHECK (currency = 'TRY'),
    status VARCHAR(20) NOT NULL,
    idempotency_key UUID NOT NULL,
    wallet_transaction_id UUID UNIQUE,
    failure_reason VARCHAR(100),
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT payments_customer_request_unique UNIQUE (customer_id, idempotency_key),
    CONSTRAINT payments_amount_valid CHECK (
        amount BETWEEN 0.01 AND 50000.00 AND amount = trunc(amount, 2)
    ),
    CONSTRAINT payments_result_valid CHECK (
        (status = 'PENDING' AND wallet_transaction_id IS NULL AND failure_reason IS NULL)
        OR (status = 'FAILED' AND wallet_transaction_id IS NULL
            AND failure_reason IS NOT NULL AND failure_reason ~ '[^[:space:]]')
        OR (status IN ('COMPLETED', 'REFUND_PENDING', 'REFUNDED')
            AND wallet_transaction_id IS NOT NULL AND failure_reason IS NULL)
    )
);

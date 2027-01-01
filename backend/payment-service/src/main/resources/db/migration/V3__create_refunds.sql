CREATE TABLE refunds (
    id UUID PRIMARY KEY,
    payment_id UUID NOT NULL REFERENCES payments (id),
    idempotency_key UUID NOT NULL,
    status VARCHAR(16) NOT NULL,
    wallet_transaction_id UUID UNIQUE,
    failure_reason VARCHAR(100),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT refunds_payment_key_unique UNIQUE (payment_id, idempotency_key),
    CONSTRAINT refunds_result_valid CHECK (
        (status = 'PENDING' AND wallet_transaction_id IS NULL AND failure_reason IS NULL)
        OR (status = 'COMPLETED' AND wallet_transaction_id IS NOT NULL AND failure_reason IS NULL)
        OR (status = 'FAILED' AND wallet_transaction_id IS NULL
            AND failure_reason IS NOT NULL AND failure_reason ~ '[^[:space:]]')
    )
);

CREATE UNIQUE INDEX refunds_one_active_or_successful ON refunds (payment_id)
    WHERE status IN ('PENDING', 'COMPLETED');

CREATE TABLE payment_operations (
    payment_id UUID PRIMARY KEY,
    customer_id UUID NOT NULL,
    merchant_user_id UUID NOT NULL,
    amount NUMERIC NOT NULL CHECK (amount BETWEEN 0.01 AND 50000.00 AND amount = trunc(amount, 2)),
    currency VARCHAR(3) NOT NULL CHECK (currency = 'TRY'),
    transaction_id UUID UNIQUE REFERENCES ledger_transactions (id),
    failure_reason VARCHAR(32),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT payment_operation_result_valid CHECK (
        (transaction_id IS NOT NULL AND failure_reason IS NULL)
        OR (transaction_id IS NULL AND failure_reason IS NOT NULL AND failure_reason IN (
            'WALLET_NOT_FOUND', 'INVALID_WALLET_TYPE', 'INACTIVE_WALLET', 'INSUFFICIENT_FUNDS', 'BALANCE_LIMIT_EXCEEDED'
        ))
    )
);

CREATE TRIGGER payment_operations_immutable BEFORE UPDATE OR DELETE OR TRUNCATE ON payment_operations
    FOR EACH STATEMENT EXECUTE FUNCTION reject_ledger_mutation();

CREATE TABLE refund_operations (
    refund_id UUID PRIMARY KEY,
    payment_id UUID NOT NULL REFERENCES payment_operations (payment_id),
    transaction_id UUID UNIQUE REFERENCES ledger_transactions (id),
    failure_reason VARCHAR(32),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT refund_operation_result_valid CHECK (
        (transaction_id IS NOT NULL AND failure_reason IS NULL)
        OR (transaction_id IS NULL AND failure_reason IS NOT NULL AND failure_reason IN (
            'INACTIVE_WALLET', 'INSUFFICIENT_FUNDS', 'BALANCE_LIMIT_EXCEEDED'
        ))
    )
);

CREATE UNIQUE INDEX refund_operations_one_success ON refund_operations (payment_id)
    WHERE transaction_id IS NOT NULL;

CREATE TRIGGER refund_operations_immutable BEFORE UPDATE OR DELETE OR TRUNCATE ON refund_operations
    FOR EACH STATEMENT EXECUTE FUNCTION reject_ledger_mutation();

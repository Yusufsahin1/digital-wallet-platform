CREATE TABLE wallet_receipts (
    id UUID PRIMARY KEY,
    wallet_id UUID NOT NULL REFERENCES wallets (id),
    idempotency_key UUID NOT NULL,
    transaction_id UUID NOT NULL UNIQUE REFERENCES ledger_transactions (id),
    balance_after NUMERIC(19, 2) NOT NULL,
    CONSTRAINT wallet_receipts_request_unique UNIQUE (wallet_id, idempotency_key),
    CONSTRAINT wallet_receipts_balance_valid CHECK (balance_after >= 0 AND balance_after <> 'NaN'::numeric)
);

CREATE TRIGGER wallet_receipts_immutable BEFORE UPDATE OR DELETE OR TRUNCATE ON wallet_receipts
    FOR EACH STATEMENT EXECUTE FUNCTION reject_ledger_mutation();

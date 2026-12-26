-- Keep wallet writes out of the opening balance check and backfill.
LOCK TABLE wallets IN SHARE ROW EXCLUSIVE MODE;

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM wallets WHERE balance <> 0) THEN
        RAISE EXCEPTION 'Reconcile nonzero wallet balances before initializing the ledger';
    END IF;
END;
$$;

CREATE TABLE ledger_accounts (
    id UUID PRIMARY KEY,
    wallet_id UUID UNIQUE REFERENCES wallets (id),
    account_type VARCHAR(16) NOT NULL,
    currency VARCHAR(3) NOT NULL DEFAULT 'TRY' CHECK (currency = 'TRY'),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT ledger_account_owner CHECK (
        (account_type = 'SYSTEM' AND wallet_id IS NULL) OR
        (account_type = 'WALLET' AND wallet_id IS NOT NULL)
    )
);

CREATE UNIQUE INDEX ledger_one_system_per_currency ON ledger_accounts (currency)
    WHERE account_type = 'SYSTEM';

INSERT INTO ledger_accounts (id, account_type) VALUES (gen_random_uuid(), 'SYSTEM');

INSERT INTO ledger_accounts (id, wallet_id, account_type, currency)
SELECT gen_random_uuid(), id, 'WALLET', currency FROM wallets;

-- Unconstrained NUMERIC preserves fractional kurus until the checks can reject them.
CREATE TABLE ledger_transactions (
    id UUID PRIMARY KEY,
    transaction_type VARCHAR(16) NOT NULL,
    amount NUMERIC NOT NULL,
    currency VARCHAR(3) NOT NULL DEFAULT 'TRY' CHECK (currency = 'TRY'),
    reversal_of UUID REFERENCES ledger_transactions (id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT ledger_transaction_type CHECK (
        transaction_type IN ('DEPOSIT', 'WITHDRAWAL', 'TRANSFER', 'PAYMENT', 'REFUND', 'REVERSAL')
    ),
    CONSTRAINT ledger_transaction_amount CHECK (
        amount > 0 AND amount < 100000000000000000 AND amount = trunc(amount, 2)
    ),
    CONSTRAINT ledger_one_reversal UNIQUE (reversal_of),
    CONSTRAINT ledger_reversal_reference CHECK (
        (transaction_type = 'REVERSAL') = (reversal_of IS NOT NULL) AND id IS DISTINCT FROM reversal_of
    )
);

CREATE TABLE ledger_entries (
    id UUID PRIMARY KEY,
    transaction_id UUID NOT NULL REFERENCES ledger_transactions (id),
    account_id UUID NOT NULL REFERENCES ledger_accounts (id),
    amount NUMERIC NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT ledger_entry_amount CHECK (
        amount <> 0 AND abs(amount) < 100000000000000000 AND amount = trunc(amount, 2)
    ),
    CONSTRAINT ledger_distinct_accounts UNIQUE (transaction_id, account_id)
);

-- At most one entry per sign, even if a later transaction tries to append a third entry.
CREATE UNIQUE INDEX ledger_one_entry_per_sign ON ledger_entries (transaction_id, (amount > 0));
CREATE INDEX ledger_account_history ON ledger_entries (account_id, created_at, id);

CREATE FUNCTION check_ledger_transaction() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
    source_id UUID;
    destination_id UUID;
    system_id UUID;
BEGIN
    SELECT account_id INTO source_id FROM ledger_entries
        WHERE transaction_id = NEW.id AND amount = -NEW.amount;
    SELECT account_id INTO destination_id FROM ledger_entries
        WHERE transaction_id = NEW.id AND amount = NEW.amount;

    IF source_id IS NULL OR destination_id IS NULL THEN
        RAISE EXCEPTION 'Ledger entries must match both sides of the transaction amount'
            USING ERRCODE = '23514';
    END IF;

    IF NEW.transaction_type = 'REVERSAL' THEN
        IF NOT EXISTS (
            SELECT 1 FROM ledger_transactions original
            JOIN ledger_entries debit ON debit.transaction_id = original.id
            JOIN ledger_entries credit ON credit.transaction_id = original.id
            WHERE original.id = NEW.reversal_of AND original.transaction_type <> 'REVERSAL'
              AND debit.account_id = destination_id AND debit.amount = -NEW.amount
              AND credit.account_id = source_id AND credit.amount = NEW.amount
        ) THEN
            RAISE EXCEPTION 'A reversal must offset the original entries' USING ERRCODE = '23514';
        END IF;
    ELSE
        SELECT id INTO STRICT system_id FROM ledger_accounts
            WHERE account_type = 'SYSTEM' AND currency = NEW.currency;

        IF (NEW.transaction_type = 'DEPOSIT') <> (source_id = system_id)
            OR (NEW.transaction_type = 'WITHDRAWAL') <> (destination_id = system_id) THEN
            RAISE EXCEPTION 'Unexpected system account for ledger transaction' USING ERRCODE = '23514';
        END IF;
    END IF;
    RETURN NULL;
END;
$$;

-- Checking the header also catches transactions with no entries at all.
CREATE CONSTRAINT TRIGGER ledger_transaction_balanced
    AFTER INSERT ON ledger_transactions
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION check_ledger_transaction();

CREATE FUNCTION reject_ledger_mutation() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'Ledger records are append-only' USING ERRCODE = '23514';
END;
$$;

CREATE TRIGGER ledger_accounts_immutable BEFORE UPDATE OR DELETE OR TRUNCATE ON ledger_accounts
    FOR EACH STATEMENT EXECUTE FUNCTION reject_ledger_mutation();
CREATE TRIGGER ledger_transactions_immutable BEFORE UPDATE OR DELETE OR TRUNCATE ON ledger_transactions
    FOR EACH STATEMENT EXECUTE FUNCTION reject_ledger_mutation();
CREATE TRIGGER ledger_entries_immutable BEFORE UPDATE OR DELETE OR TRUNCATE ON ledger_entries
    FOR EACH STATEMENT EXECUTE FUNCTION reject_ledger_mutation();

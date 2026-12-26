-- Wallets opened between V2 and the posting service have no ledger account yet.
LOCK TABLE wallets IN SHARE ROW EXCLUSIVE MODE;

DO $$
BEGIN
    IF EXISTS (
        SELECT 1 FROM wallets w
        WHERE w.balance <> 0
          AND NOT EXISTS (SELECT 1 FROM ledger_accounts a WHERE a.wallet_id = w.id)
    ) THEN
        RAISE EXCEPTION 'Reconcile nonzero wallets without ledger accounts before backfill';
    END IF;
END;
$$;

INSERT INTO ledger_accounts (id, wallet_id, account_type, currency)
SELECT gen_random_uuid(), w.id, 'WALLET', w.currency
FROM wallets w
WHERE NOT EXISTS (SELECT 1 FROM ledger_accounts a WHERE a.wallet_id = w.id);

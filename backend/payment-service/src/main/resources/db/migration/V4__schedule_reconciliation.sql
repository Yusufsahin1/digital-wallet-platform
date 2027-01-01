ALTER TABLE payments
    ADD COLUMN next_check_at TIMESTAMPTZ,
    ADD COLUMN retry_delay INTERVAL;

ALTER TABLE refunds
    ADD COLUMN next_check_at TIMESTAMPTZ,
    ADD COLUMN retry_delay INTERVAL;

CREATE INDEX payments_pending_checks ON payments (COALESCE(next_check_at, created_at), id)
    WHERE status = 'PENDING';

CREATE INDEX refunds_pending_checks ON refunds (COALESCE(next_check_at, created_at), id)
    WHERE status = 'PENDING';

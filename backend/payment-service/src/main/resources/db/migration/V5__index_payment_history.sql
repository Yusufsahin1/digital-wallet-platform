CREATE INDEX payments_customer_history ON payments (customer_id, created_at DESC, id DESC);
CREATE INDEX payments_merchant_history ON payments (merchant_id, created_at DESC, id DESC);

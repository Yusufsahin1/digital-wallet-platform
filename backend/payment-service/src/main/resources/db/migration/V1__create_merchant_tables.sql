CREATE TABLE merchant_applications (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL,
    business_name VARCHAR(150) NOT NULL CHECK (btrim(business_name) <> ''),
    business_description VARCHAR(500) NOT NULL CHECK (btrim(business_description) <> ''),
    status VARCHAR(16) NOT NULL,
    rejection_reason VARCHAR(500),
    reviewed_by UUID,
    reviewed_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (id, user_id),
    CONSTRAINT merchant_application_review_valid CHECK (
        (status = 'PENDING' AND reviewed_by IS NULL AND reviewed_at IS NULL AND rejection_reason IS NULL)
        OR (status = 'APPROVED' AND reviewed_by IS NOT NULL AND reviewed_at IS NOT NULL AND rejection_reason IS NULL)
        OR (status = 'REJECTED' AND reviewed_by IS NOT NULL AND reviewed_at IS NOT NULL
            AND rejection_reason IS NOT NULL AND btrim(rejection_reason) <> '')
    )
);

-- A rejection releases the slot without deleting the application history.
CREATE UNIQUE INDEX merchant_applications_active_unique ON merchant_applications (user_id)
    WHERE status IN ('PENDING', 'APPROVED');

CREATE INDEX merchant_applications_history ON merchant_applications (user_id, created_at DESC, id DESC);

CREATE TABLE merchants (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL UNIQUE,
    application_id UUID NOT NULL UNIQUE,
    merchant_code VARCHAR(12) NOT NULL CHECK (merchant_code ~ '^MRC-[0-9]{8}$'),
    business_name VARCHAR(150) NOT NULL CHECK (btrim(business_name) <> ''),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT merchants_code_unique UNIQUE (merchant_code),
    FOREIGN KEY (application_id, user_id) REFERENCES merchant_applications (id, user_id)
);

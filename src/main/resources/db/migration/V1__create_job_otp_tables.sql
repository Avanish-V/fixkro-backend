-- Job Lifecycle OTP Challenges
CREATE TABLE IF NOT EXISTS job_otp_challenges (
    id UUID PRIMARY KEY,
    order_id VARCHAR(255) NOT NULL,
    assignment_id BIGINT NOT NULL,
    purpose VARCHAR(32) NOT NULL,
    otp_hash VARCHAR(128) NOT NULL,
    otp_encrypted TEXT NOT NULL,
    encryption_nonce VARCHAR(64) NOT NULL,
    key_version VARCHAR(30) NOT NULL,
    hmac_key_version VARCHAR(30) NOT NULL,
    status VARCHAR(20) NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    attempts INTEGER NOT NULL DEFAULT 0,
    max_attempts INTEGER NOT NULL DEFAULT 5,
    resend_count INTEGER NOT NULL DEFAULT 0,
    last_sent_at TIMESTAMPTZ NULL,
    verified_at TIMESTAMPTZ NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_job_otp_order FOREIGN KEY (order_id) REFERENCES orders(order_id) ON DELETE CASCADE,
    CONSTRAINT fk_job_otp_assignment FOREIGN KEY (assignment_id) REFERENCES job_assigning(id) ON DELETE CASCADE
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_active_job_otp
    ON job_otp_challenges(order_id, purpose)
    WHERE status = 'ACTIVE';

CREATE INDEX IF NOT EXISTS idx_job_otp_order_purpose_status
    ON job_otp_challenges(order_id, purpose, status);

CREATE INDEX IF NOT EXISTS idx_job_otp_expiry_cleanup
    ON job_otp_challenges(status, expires_at);

-- Booking-and-Purpose Level Failed Attempt Lockout (survives challenge regeneration)
CREATE TABLE IF NOT EXISTS job_otp_lockouts (
    order_id VARCHAR(255) NOT NULL,
    purpose VARCHAR(32) NOT NULL,
    failed_attempts INTEGER NOT NULL DEFAULT 0,
    locked_until TIMESTAMPTZ NULL,
    last_failed_at TIMESTAMPTZ NULL,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (order_id, purpose),
    CONSTRAINT fk_job_otp_lockout_order FOREIGN KEY (order_id) REFERENCES orders(order_id) ON DELETE CASCADE
);

-- Independent Delivery Attempts Tracking
CREATE TABLE IF NOT EXISTS job_otp_delivery_attempts (
    id UUID PRIMARY KEY,
    challenge_id UUID NOT NULL,
    channel VARCHAR(20) NOT NULL,
    delivery_status VARCHAR(20) NOT NULL,
    provider_message_id VARCHAR(255) NULL,
    retry_count INTEGER NOT NULL DEFAULT 0,
    last_error VARCHAR(500) NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    delivered_at TIMESTAMPTZ NULL,
    CONSTRAINT fk_delivery_challenge FOREIGN KEY (challenge_id) REFERENCES job_otp_challenges(id) ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_job_otp_delivery_challenge
    ON job_otp_delivery_attempts(challenge_id, created_at);

-- Transactional Notification Outbox
CREATE TABLE IF NOT EXISTS job_otp_outbox (
    id UUID PRIMARY KEY,
    event_type VARCHAR(64) NOT NULL,
    aggregate_id UUID NOT NULL,
    order_id VARCHAR(255) NOT NULL,
    status VARCHAR(20) NOT NULL,
    retry_count INTEGER NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    last_error VARCHAR(500) NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    processed_at TIMESTAMPTZ NULL
);

CREATE INDEX IF NOT EXISTS idx_job_otp_outbox_poll
    ON job_otp_outbox(status, next_attempt_at);

-- Idempotency Keys
CREATE TABLE IF NOT EXISTS job_otp_idempotency_keys (
    id UUID PRIMARY KEY,
    actor_uid VARCHAR(255) NOT NULL,
    order_id VARCHAR(255) NOT NULL,
    operation VARCHAR(64) NOT NULL,
    idempotency_key VARCHAR(128) NOT NULL,
    response_status INTEGER NOT NULL,
    response_body TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_job_otp_idempotency
    ON job_otp_idempotency_keys(actor_uid, order_id, operation, idempotency_key);

-- Persistent Rate Limit Buckets (multi-instance safe)
CREATE TABLE IF NOT EXISTS job_otp_rate_limits (
    bucket_key VARCHAR(255) PRIMARY KEY,
    request_count INTEGER NOT NULL,
    window_start TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- Booking Lifecycle & OTP Audit Trail (no plaintext OTP or secrets)
CREATE TABLE IF NOT EXISTS booking_lifecycle_events (
    id UUID PRIMARY KEY,
    order_id VARCHAR(255) NOT NULL,
    actor_uid VARCHAR(255) NOT NULL,
    actor_type VARCHAR(32) NOT NULL,
    event_type VARCHAR(64) NOT NULL,
    previous_status VARCHAR(32) NULL,
    new_status VARCHAR(32) NULL,
    challenge_id UUID NULL,
    metadata TEXT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_booking_lifecycle_order
    ON booking_lifecycle_events(order_id, created_at);

-- Add dispute flag to orders if not present
ALTER TABLE orders ADD COLUMN IF NOT EXISTS has_active_dispute BOOLEAN NOT NULL DEFAULT FALSE;

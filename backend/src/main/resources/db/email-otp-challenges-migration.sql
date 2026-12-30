-- CloudLens Email OTP Verification Challenge & Rate Limit Tables
-- Safe to run repeatedly on PostgreSQL / Prisma Postgres.
-- All timestamp columns store UTC timestamps.

BEGIN;

CREATE TABLE IF NOT EXISTS email_otp_challenges (
    id BIGSERIAL PRIMARY KEY,
    email VARCHAR(255) NOT NULL UNIQUE,
    otp_hash VARCHAR(160) NOT NULL,
    expires_at TIMESTAMP(6) WITHOUT TIME ZONE NOT NULL,
    last_sent_at TIMESTAMP(6) WITHOUT TIME ZONE NOT NULL,
    attempt_count INTEGER NOT NULL DEFAULT 0,
    invalidated BOOLEAN NOT NULL DEFAULT FALSE,
    verified_at TIMESTAMP(6) WITHOUT TIME ZONE,
    verification_expires_at TIMESTAMP(6) WITHOUT TIME ZONE,
    consumed_at TIMESTAMP(6) WITHOUT TIME ZONE,
    created_at TIMESTAMP(6) WITHOUT TIME ZONE NOT NULL DEFAULT (CURRENT_TIMESTAMP AT TIME ZONE 'UTC'),
    updated_at TIMESTAMP(6) WITHOUT TIME ZONE NOT NULL DEFAULT (CURRENT_TIMESTAMP AT TIME ZONE 'UTC')
);

CREATE INDEX IF NOT EXISTS idx_email_otp_challenges_expires_at
    ON email_otp_challenges (expires_at);

CREATE INDEX IF NOT EXISTS idx_email_otp_challenges_consumed_at
    ON email_otp_challenges (consumed_at);

CREATE INDEX IF NOT EXISTS idx_email_otp_challenges_verification_expires_at
    ON email_otp_challenges (verification_expires_at);

CREATE INDEX IF NOT EXISTS idx_email_otp_challenges_updated_at
    ON email_otp_challenges (updated_at);

CREATE TABLE IF NOT EXISTS otp_rate_limits (
    id BIGSERIAL PRIMARY KEY,
    rate_key VARCHAR(160) NOT NULL UNIQUE,
    window_started_at TIMESTAMP(6) WITHOUT TIME ZONE NOT NULL,
    request_count INTEGER NOT NULL DEFAULT 0,
    updated_at TIMESTAMP(6) WITHOUT TIME ZONE NOT NULL DEFAULT (CURRENT_TIMESTAMP AT TIME ZONE 'UTC')
);

CREATE INDEX IF NOT EXISTS idx_otp_rate_limits_window_started_at
    ON otp_rate_limits (window_started_at);

COMMIT;

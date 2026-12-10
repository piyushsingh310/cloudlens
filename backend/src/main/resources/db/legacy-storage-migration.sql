-- CloudLens Non-Phase-4 Non-Destructive Storage Accounting & Schema Migration
-- Safe to run repeatedly. Does NOT drop legacy columns or delete existing rows.
-- Preserves ambiguous legacy URLs as unresolved until LegacyStorageReconciliationService verifies them against aws.s3.bucket-name.

BEGIN;

-- 1. Ensure compressed_object_key and legacy reference / reconciliation columns exist
ALTER TABLE media_uploads
    ADD COLUMN IF NOT EXISTS compressed_object_key VARCHAR(1000),
    ADD COLUMN IF NOT EXISTS legacy_raw_url VARCHAR(2000),
    ADD COLUMN IF NOT EXISTS legacy_compressed_url VARCHAR(2000),
    ADD COLUMN IF NOT EXISTS storage_accounting_unresolved BOOLEAN;

-- 2. Move any URL-like value previously copied into compressed_object_key into legacy_compressed_url
UPDATE media_uploads
SET legacy_compressed_url = COALESCE(NULLIF(BTRIM(legacy_compressed_url), ''), compressed_object_key),
    compressed_object_key = NULL,
    storage_accounting_unresolved = TRUE
WHERE compressed_object_key IS NOT NULL
  AND BTRIM(compressed_object_key) <> ''
  AND (
      compressed_object_key ~* '^[a-z][a-z0-9+.-]*://'
      OR compressed_object_key ~ '[?#]'
      OR compressed_object_key LIKE '/%'
  );

-- 3. Preserve compressed_s3_url non-destructively (plain keys copied safely; URLs staged in legacy_compressed_url)
DO $$
BEGIN
    IF EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_name = 'media_uploads' AND column_name = 'compressed_s3_url'
    ) THEN
        UPDATE media_uploads
        SET compressed_object_key = BTRIM(compressed_s3_url)
        WHERE (compressed_object_key IS NULL OR BTRIM(compressed_object_key) = '')
          AND compressed_s3_url IS NOT NULL
          AND BTRIM(compressed_s3_url) <> ''
          AND compressed_s3_url !~* '^[a-z][a-z0-9+.-]*:'
          AND compressed_s3_url !~ '[?#\\]'
          AND BTRIM(compressed_s3_url) NOT LIKE '/%'
          AND BTRIM(compressed_s3_url) NOT LIKE '%//%'
          AND BTRIM(compressed_s3_url) !~ '(^|/)(\.\.?)(/|$)';

        UPDATE media_uploads
        SET legacy_compressed_url = COALESCE(NULLIF(BTRIM(legacy_compressed_url), ''), compressed_s3_url),
            storage_accounting_unresolved = TRUE
        WHERE compressed_s3_url IS NOT NULL
          AND BTRIM(compressed_s3_url) <> ''
          AND (compressed_object_key IS NULL OR BTRIM(compressed_object_key) = '');
    END IF;
END $$;

-- 4. Move any URL-like value previously written to raw_object_key into legacy_raw_url for bucket-validated normalization
UPDATE media_uploads
SET legacy_raw_url = COALESCE(NULLIF(BTRIM(legacy_raw_url), ''), raw_object_key),
    raw_object_key = NULL,
    storage_accounting_unresolved = TRUE
WHERE raw_object_key IS NOT NULL
  AND BTRIM(raw_object_key) <> ''
  AND (
      raw_object_key ~* '^[a-z][a-z0-9+.-]*://'
      OR raw_object_key ~ '[?#]'
      OR raw_object_key LIKE '/%'
  );

-- 5. Preserve raw_s3_url non-destructively without dropping the column or guessing unverified bucket hosts
DO $$
BEGIN
    IF EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_name = 'media_uploads' AND column_name = 'raw_s3_url'
    ) THEN
        UPDATE media_uploads
        SET raw_object_key = BTRIM(raw_s3_url)
        WHERE (raw_object_key IS NULL OR BTRIM(raw_object_key) = '')
          AND raw_s3_url IS NOT NULL
          AND BTRIM(raw_s3_url) <> ''
          AND raw_s3_url !~* '^[a-z][a-z0-9+.-]*:'
          AND raw_s3_url !~ '[?#\\]'
          AND BTRIM(raw_s3_url) NOT LIKE '/%'
          AND BTRIM(raw_s3_url) NOT LIKE '%//%'
          AND BTRIM(raw_s3_url) !~ '(^|/)(\.\.?)(/|$)';

        UPDATE media_uploads
        SET legacy_raw_url = COALESCE(NULLIF(BTRIM(legacy_raw_url), ''), raw_s3_url),
            storage_accounting_unresolved = TRUE
        WHERE raw_s3_url IS NOT NULL
          AND BTRIM(raw_s3_url) <> ''
          AND (raw_object_key IS NULL OR BTRIM(raw_object_key) = '');
    END IF;
END $$;

-- 6. Ensure upload/cleanup lifecycle columns exist
ALTER TABLE media_uploads
    ADD COLUMN IF NOT EXISTS upload_url_expires_at TIMESTAMP(6) WITHOUT TIME ZONE,
    ADD COLUMN IF NOT EXISTS cleanup_eligible_at TIMESTAMP(6) WITHOUT TIME ZONE,
    ADD COLUMN IF NOT EXISTS cleanup_lease_until TIMESTAMP(6) WITHOUT TIME ZONE,
    ADD COLUMN IF NOT EXISTS cleanup_attempts INTEGER DEFAULT 0,
    ADD COLUMN IF NOT EXISTS last_cleanup_error VARCHAR(500),
    ADD COLUMN IF NOT EXISTS deleted_at TIMESTAMP(6) WITHOUT TIME ZONE;

-- 7. Update check constraints non-destructively
ALTER TABLE media_uploads DROP CONSTRAINT IF EXISTS media_uploads_status_check;
ALTER TABLE media_uploads
    ADD CONSTRAINT media_uploads_status_check
        CHECK (status IN ('PENDING', 'PROCESSING', 'COMPLETED', 'FAILED'));

ALTER TABLE media_uploads DROP CONSTRAINT IF EXISTS media_uploads_reservation_status_check;
ALTER TABLE media_uploads
    ADD CONSTRAINT media_uploads_reservation_status_check
        CHECK (reservation_status IN ('RESERVED', 'RETAINED', 'PENDING_CLEANUP', 'RELEASED', 'EXPIRED'));

COMMIT;

-- 8. Verification query: inspect all unresolved storage records (regardless of deleted_at)
SELECT id, user_id, status, original_name, raw_object_key, legacy_raw_url,
       compressed_object_key, legacy_compressed_url, original_size_bytes,
       reserved_bytes, reservation_status, storage_accounting_unresolved, deleted_at
FROM media_uploads
WHERE reservation_status IS NULL
   OR storage_accounting_unresolved = TRUE
   OR (reservation_status IN ('RESERVED', 'RETAINED', 'PENDING_CLEANUP', 'EXPIRED') AND reserved_bytes IS NULL)
   OR raw_object_key IS NULL
   OR BTRIM(raw_object_key) = ''
ORDER BY id;

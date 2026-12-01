-- Server-assigned origin of verification decisions.
-- MANUAL: advisory decision posted through POST /api/v1/verifications; never changes entity status.
-- CANONICAL: written by a canonical workflow in the same transaction as the status change it records.
-- Existing rows are intentionally NOT backfilled: their origin cannot be established reliably, so they
-- stay NULL (legacy, unclassified) until an explicitly approved classification policy exists.
-- The application always writes a non-null origin for new rows.
-- Adding a nullable column without a default is a metadata-only change in PostgreSQL.
ALTER TABLE public.verification_records
    ADD COLUMN origin VARCHAR(16);

ALTER TABLE public.verification_records
    ADD CONSTRAINT ck_verification_origin CHECK (origin IS NULL OR origin IN ('MANUAL', 'CANONICAL'));

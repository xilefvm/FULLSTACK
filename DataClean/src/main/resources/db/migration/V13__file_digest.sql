-- SHA-256 of the uploaded bytes. Identical uploads with the same schema version, format, sheet and
-- retention option reuse the existing run instead of validating the file again.
ALTER TABLE validation_run ADD COLUMN file_sha256 text;

CREATE INDEX validation_run_by_file ON validation_run (file_sha256, schema_name, schema_version)
    WHERE file_sha256 IS NOT NULL;

ALTER TABLE validation_run ADD COLUMN ignored_columns jsonb NOT NULL DEFAULT '[]'::jsonb;

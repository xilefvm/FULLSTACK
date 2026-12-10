ALTER TABLE validation_run ADD COLUMN launch_failures integer NOT NULL DEFAULT 0 CHECK (launch_failures >= 0);

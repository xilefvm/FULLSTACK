-- The format and sheet checks were created without fixed names (the sheet check spans two columns),
-- so they are located by their definition rather than by name.
DO $$
DECLARE
    constraint_name text;
BEGIN
    FOR constraint_name IN
        SELECT conname FROM pg_constraint
        WHERE conrelid = 'validation_run'::regclass AND contype = 'c'
          AND (pg_get_constraintdef(oid) LIKE '%input_format%' OR pg_get_constraintdef(oid) LIKE '%sheet_name%')
    LOOP
        EXECUTE format('ALTER TABLE validation_run DROP CONSTRAINT %I', constraint_name);
    END LOOP;
END $$;

ALTER TABLE validation_run ADD CONSTRAINT validation_run_input_format_check
    CHECK (input_format IN ('CSV', 'JSONL', 'XLSX', 'XLS', 'JSON', 'XML', 'FIXED_WIDTH'));
ALTER TABLE validation_run ADD CONSTRAINT validation_run_sheet_name_check
    CHECK (sheet_name IS NULL OR input_format IN ('XLSX', 'XLS'));

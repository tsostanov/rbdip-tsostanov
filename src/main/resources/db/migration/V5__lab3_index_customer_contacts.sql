SET LOCAL lock_timeout = '2s';

-- On a live database this index can be built concurrently before running Flyway.
CREATE UNIQUE INDEX IF NOT EXISTS customers_split_contact_unique
    ON customers (first_name, last_name, address, phone) NULLS NOT DISTINCT;

DO $$
BEGIN
    IF NOT (SELECT indisvalid FROM pg_index WHERE indexrelid = 'customers_split_contact_unique'::regclass) THEN
        RAISE EXCEPTION 'Rebuild the invalid customers_split_contact_unique index before migrating';
    END IF;
END;
$$;
